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
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.MusicNote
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.glam.FilterArt
import com.clipverse.app.feature.glam.FilterGroups
import com.clipverse.app.feature.glam.FilterName
import com.clipverse.app.feature.glam.FilterThumbs
import com.clipverse.app.feature.glam.FilterWheel
import com.clipverse.app.feature.glam.Filters
import com.clipverse.app.feature.glam.GlamEffect
import com.clipverse.app.feature.glam.GlamEngine
import com.clipverse.app.feature.glam.GlamPanel
import com.clipverse.app.feature.glam.GlamSettings
import com.clipverse.app.feature.glam.GlamSheet
import com.clipverse.app.feature.glam.HideStyle
import com.clipverse.app.feature.glam.shade
import com.clipverse.app.feature.glam.VoiceFx
import com.clipverse.app.feature.glam.VoiceStyle
import com.clipverse.app.feature.sounds.SoundHub
import com.clipverse.app.feature.sounds.SoundTape
import com.clipverse.app.feature.sounds.label
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/*
 * ClipVerse's own camera (Record a video), TikTok / CapCut style:
 *  - flip front / back, flash (torch), timer 3 s / 10 s, length 15 s / 60 s / 3 min
 *  - tap the big button to record, tap again to pause, record more parts, then the tick
 *  - filters: round pictures around the record button, swipe to change (feature/glam/Filters.kt); Photo mode takes a picture in full size
 *  - Glam (make-up, jewellery, smooth skin), Hide My Face and a changed voice (feature/glam); all effects start only when they are chosen
 * [onDone] gets the video file; [onFallback] = the phone's own camera app (when permission is refused or the camera fails);
 * [onPhoto] gets a photo without effects and what was chosen for it (null = there is no Photo mode here); [filter] = the filter that is on at the start, [photoFirst] = begin in Photo mode.
 */
@Composable
fun CameraScreen(onDone: (Uri) -> Unit, onClose: () -> Unit, onFallback: () -> Unit, open: GlamSheet? = null, onPhoto: ((android.graphics.Bitmap, GlamSettings) -> Unit)? = null, filter: String? = null, photoFirst: Boolean = false) {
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
        if (camOk) CameraBody(micOk, onDone, onClose, onFallback, open, onPhoto, filter, photoFirst && onPhoto != null)
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun CameraBody(withAudio: Boolean, onDone: (Uri) -> Unit, onClose: () -> Unit, onFallback: () -> Unit, open: GlamSheet?, onPhoto: ((android.graphics.Bitmap, GlamSettings) -> Unit)?, filter: String?, photoFirst: Boolean) {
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
    var engine by remember { mutableStateOf<GlamEngine?>(null) }
    // with a filter the camera is asked like for the screen: it may look longer when it is dark (see CameraLight)
    val capture = remember(engine != null) {
        CameraLight.video(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.FHD, androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build(), engine != null)
    }
    val info = remember { CameraInfo() }

    // Photo mode: the phone takes a real photo in full size, the effects are drawn on it afterwards
    var photo by remember { mutableStateOf(photoFirst) }
    var taking by remember { mutableStateOf(false) }
    val still = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setResolutionSelector(
            ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(android.util.Size(3840, 2160), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()).build()
    }

    // ---- Glam Camera and Hide My Face. The engine starts only when one of them is chosen; without it the camera works as always.
    val scope = rememberCoroutineScope()
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var glam by remember { mutableStateOf(GlamSettings(smooth = 0f)) }
    var sheet by remember { mutableStateOf<GlamSheet?>(null) }
    var voice by remember { mutableStateOf(VoiceStyle.ORIGINAL) }
    var faces by remember { mutableIntStateOf(-1) }
    var discard by remember { mutableStateOf(false) }           // the recording that is just ending must not be used
    var voiceAt by remember { mutableIntStateOf(-1) }           // the voice is being changed: percent
    var voiceFailed by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }

    // ---- a song for the video ("Add sound", or "Use this sound" on somebody's video): the phone plays it while the camera films
    val sound = SoundHub.pending; val songs = SoundHub.duet == null
    var tape by remember { mutableStateOf<SoundTape?>(null) }; var pickSound by remember { mutableStateOf(false) }; var soundComes by remember { mutableStateOf(false) }; var songComes by remember { mutableStateOf(false) }
    fun noSound() { SoundHub.pending = null; tape?.release(); tape = null; songComes = false }
    LaunchedEffect(sound?.url, sound?.startMs, songs) {
        val s = sound?.takeIf { songs }; tape?.release(); tape = null; soundComes = false
        if (s != null) { soundComes = true; try { val f = com.clipverse.app.feature.sounds.SoundFiles.get(ctx, s); tape = SoundTape(ctx).also { it.load(f, s.startMs) } } catch (c: CancellationException) { throw c } catch (x: Exception) { android.widget.Toast.makeText(ctx, x.message ?: "The sound could not be added.", android.widget.Toast.LENGTH_LONG).show(); SoundHub.pending = null }; soundComes = false }
    }
    DisposableEffect(Unit) { onDispose { tape?.release() } }
    DisposableEffect(owner) { val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) tape?.let { s -> songComes = false; if (recording == null) s.back() else { if (!paused) { recording?.pause(); paused = true }; s.pause() } } }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) } }

    // the camera starts anew when the first filter is chosen: until its first picture is there, the last one stays on the screen (it was black for almost a second)
    var hold by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(hold) { if (hold != null) { delay(2500); hold = null } }

    fun change(s: GlamSettings) { glam = s; engine?.settings = s }
    /** the effects do not work on this phone: back to the normal camera, and never with a face that should be hidden */
    fun effectsFailed(e: GlamEngine, why: Throwable) {
        if (engine !== e) return
        com.clipverse.app.core.util.CrashReport.crumb("glam camera failed: ${why.javaClass.simpleName} ${why.message}")
        if (recording != null) { discard = true; recording?.stop() }
        val hid = glam.hiding
        engine = null; glam = GlamSettings(smooth = 0f); sheet = null; faces = -1; hold = null
        android.widget.Toast.makeText(ctx, if (hid) "Hide My Face does not work on this phone." else "Camera effects do not work on this phone.", android.widget.Toast.LENGTH_LONG).show()
    }
    fun startEngine(first: GlamSettings) {
        val app = ctx.applicationContext
        val e = GlamEngine({ FilterArt.bitmap(app, it) }) { why -> main.post { engine?.let { effectsFailed(it, why) } } }
        val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        if (am.isLowRamDevice || mem.totalMem < 3_400_000_000L || Runtime.getRuntime().availableProcessors() < 8) e.maxSide = 1280
        e.onFaces = { n -> main.post { faces = n } }
        // (a face that is about to be hidden is not held: it must not be seen any more)
        if (!first.hiding) hold = runCatching { previewView.bitmap }.getOrNull()?.asImageBitmap()
        // the camera looks for its own light for a moment after the start, that is not shown either
        e.onFirst = { scope.launch { var n = 0; while (!info.settled && n++ < 14) delay(70); delay(90); hold = null } }
        glam = first; e.settings = first; engine = e
    }
    /** another filter; the first one also makes the skin smooth */
    fun choose(id: String) {
        if (id == glam.filterId) return
        if (engine == null) { if (id != "none" && recording == null) startEngine(GlamSettings(smooth = GlamSettings.SMOOTH, filterId = id)); return }
        change(if (id == "none" && glam.look.empty && glam.jewel.empty && !glam.hiding) GlamSettings(smooth = 0f)
            else glam.copy(filterId = id, smooth = if (glam.plain || glam.smooth <= 0f && glam.filter.none) GlamSettings.SMOOTH else glam.smooth))
    }
    fun openSheet(k: GlamSheet) {
        sheet = k
        if (k == GlamSheet.VOICE) return
        if (engine == null) {
            if (recording != null) return
            // the first look: natural for Glam, blur for Hide My Face, a clear skin for Beauty, so something happens at once
            startEngine(when (k) { GlamSheet.GLAM -> GlamSettings(lookId = "natural"); GlamSheet.HIDE -> GlamSettings(smooth = 0f, hide = HideStyle.BLUR); else -> GlamSettings(smooth = GlamSettings.SMOOTH, filterId = "clear") })
            if (k != GlamSheet.BEAUTY) { front = true; torch = false }
        } else if (k == GlamSheet.HIDE && !glam.hiding) change(glam.copy(hide = HideStyle.BLUR))
        else if (k == GlamSheet.GLAM && !glam.hiding && glam.look.empty) change(glam.copy(lookId = "natural", smooth = if (glam.smooth <= 0f) .45f else glam.smooth))
        else if (k == GlamSheet.BEAUTY && glam.plain) change(GlamSettings(smooth = GlamSettings.SMOOTH, filterId = "clear"))
    }
    LaunchedEffect(Unit) { if (open != null) openSheet(open) else if (filter != null) { front = true; choose(filter) } }
    DisposableEffect(Unit) { onDispose { engine?.close() } }

    // bind the camera (again when it is flipped, for photos, or when the effects start; not while recording)
    DisposableEffect(front, engine, photo) {
        val e = engine
        val future = ProcessCameraProvider.getInstance(ctx)
        var provider: ProcessCameraProvider? = null
        var gone = false
        // only what belongs to this page is taken off at the end: a page that closes late must not take the camera away from the next one
        var mine: Array<androidx.camera.core.UseCase> = emptyArray()
        future.addListener({
            if (gone) return@addListener
            try {
                provider = future.get()
                val preview = CameraLight.listen(Preview.Builder(), info).build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider?.unbindAll()
                val which = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val out: androidx.camera.core.UseCase = if (photo) still else capture; mine = arrayOf(preview, out)
                camera = if (e == null) provider?.bindToLifecycle(owner, which, preview, out)
                else provider?.bindToLifecycle(owner, which, androidx.camera.core.UseCaseGroup.Builder().addUseCase(preview).addUseCase(out)
                    .addEffect(GlamEffect.of(e, photo) { why -> main.post { effectsFailed(e, why) } }).build())
                camera?.let { if (e == null || photo) CameraLight.usual(it) else CameraLight.longer(it, 15) }
                camera?.cameraControl?.enableTorch(torch && !front)
            } catch (x: Exception) {
                com.clipverse.app.core.util.CrashReport.crumb("camera bind failed: ${x.message}")
                if (e != null) effectsFailed(e, x) else onFallback()
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { gone = true; runCatching { provider?.unbind(*mine) }; if (e != null && engine !== e) e.close() }
    }
    // the way the phone is held: a face can only be found when it stands upright
    // In Photo mode the effect gets the pictures of the screen, those stand upright already; for a video it gets them as the sensor sees them.
    LaunchedEffect(engine, camera, deviceRot, photo) { val c = camera; val e = engine; if (c != null && e != null) e.turn = if (photo) (360 - 90 * deviceRot) % 360 else c.cameraInfo.getSensorRotationDegrees(deviceRot) }
    LaunchedEffect(torch, camera) { runCatching { camera?.cameraControl?.enableTorch(torch && !front) } }
    // the filters know how noisy the pictures are; and when it is still very dark, the camera may look a little longer
    LaunchedEffect(engine, camera, photo) {
        val e = engine ?: return@LaunchedEffect; val c = camera ?: return@LaunchedEffect; var dark = 0; var more = photo
        while (true) {
            delay(500); e.noisy = com.clipverse.app.feature.glam.Light.noisy(info.iso)
            if (more || recording != null || e.light < 4.5f) dark = 0 else if (++dark >= 4) { more = true; CameraLight.longer(c, 10) }
        }
    }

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
    fun roll() {
        // 9:16 = always a standing video; 16:9 = a lying video, turned the way the phone is held (sideways left / right)
        capture.targetRotation = if (!wide) android.view.Surface.ROTATION_0
            else if (deviceRot == android.view.Surface.ROTATION_270) android.view.Surface.ROTATION_270 else android.view.Surface.ROTATION_90
        val pending = capture.output.prepareRecording(ctx, FileOutputOptions.Builder(file).build())
        recording = (if (withAudio) pending.withAudioEnabled() else pending).start(ContextCompat.getMainExecutor(ctx)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> tape?.mark()
                is VideoRecordEvent.Status -> recordedMs = ev.recordingStats.recordedDurationNanos / 1_000_000L
                is VideoRecordEvent.Pause -> { recordedMs = maxOf(recordedMs, ev.recordingStats.recordedDurationNanos / 1_000_000L); tape?.waitAt(recordedMs) }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    // the song goes into the video from the place where it was at the first picture
                    if (discard || ev.hasError() && ev.error != VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED) tape?.back() else tape?.let { it.pause(); com.clipverse.app.core.util.CrashReport.crumb("song: from ${it.begun}, film $recordedMs, song ${it.played}"); if (!it.failed) SoundHub.pending = SoundHub.pending?.copy(startMs = it.begun, sung = true) }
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
    /** with a song: it starts first, the film a moment later */
    fun startRecording() { val s = tape; if (soundComes) android.widget.Toast.makeText(ctx, "The sound is still loading. One moment.", android.widget.Toast.LENGTH_SHORT).show() else if (s == null) roll() else if (!songComes) { songComes = true; s.start { songComes = false; if (recording == null) roll() } } }
    /** after a pause: the song first runs up to the place where the film stopped, so the next part fits to it */
    fun goOn() { val s = tape; if (s == null) { recording?.resume(); paused = false } else if (!songComes) { songComes = true; s.goOn(recordedMs) { songComes = false; if (recording != null && !finishing) { recording?.resume(); paused = false } else s.pause() } } }
    fun finish() { if (recording != null) { finishing = true; songComes = false; tape?.pause(); recording?.stop() } }
    /** X or back: an open list closes first; something that is already recorded is never lost without a question */
    fun leave() {
        when {
            finishing || voiceAt >= 0 || voiceFailed -> Unit
            sheet != null -> sheet = null
            recording != null -> { if (songComes) { songComes = false; tape?.pause(); tape?.waitAt(recordedMs) }; if (!paused) { recording?.pause(); paused = true }; askLeave = true }
            songComes -> { songComes = false; tape?.back() }
            else -> onClose()
        }
    }
    BackHandler { leave() }

    fun takePhoto() {
        val give = onPhoto ?: return
        if (taking) return
        taking = true
        fun got(b: android.graphics.Bitmap?) { taking = false; if (b != null) give(b, glam) else android.widget.Toast.makeText(ctx, "The photo could not be taken. Please try again.", android.widget.Toast.LENGTH_SHORT).show() }
        /** what the screen shows is used when the phone does not give a photo */
        fun fromScreen() { val e = engine; if (e == null) got(previewView.bitmap) else e.takePhoto(false) { b -> main.post { got(b) } } }
        val mirror = front
        still.targetRotation = deviceRot
        runCatching {
            still.takePicture(kotlinx.coroutines.Dispatchers.IO.asExecutor(), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: androidx.camera.core.ImageProxy) { val b = runCatching { CameraPhoto.read(image, mirror) }.getOrNull(); image.close(); main.post { if (b != null) got(b) else fromScreen() } }
                override fun onError(why: androidx.camera.core.ImageCaptureException) { com.clipverse.app.core.util.CrashReport.crumb("photo failed: ${why.message}"); main.post { fromScreen() } }
            })
        }.onFailure { fromScreen() }
    }

    // timer countdown, then record
    LaunchedEffect(countdown) {
        if (countdown > 0) { delay(1000); countdown--; if (countdown == 0) { if (photo) takePhoto() else if (recording == null) startRecording() else goOn() } }
    }
    // length limit; a song that is over ends the video too (but not a very short sound)
    val whole = tape?.left?.takeIf { it in 3000 until Long.MAX_VALUE }; val most = minOf(limitSec * 1000L, whole ?: Long.MAX_VALUE)
    LaunchedEffect(recordedMs, tape?.ended) { if (recording != null && (recordedMs >= limitSec * 1000L || whole != null && tape?.ended == true)) finish() }

    fun onShutter() {
        if (photo) { if (countdown > 0) countdown = 0 else if (timer > 0) countdown = timer else takePhoto(); return }
        when {
            countdown > 0 -> countdown = 0
            recording == null -> if (timer > 0) countdown = timer else startRecording()
            paused -> if (timer > 0) countdown = timer else goOn()
            else -> { recording?.pause(); paused = true }
        }
    }

    // the small pictures of the filters show the user's own picture; new ones every few seconds while the wheel is there
    val thumbs = remember { FilterThumbs() }
    val wheel = recording == null && sheet == null && countdown == 0
    LaunchedEffect(engine, wheel) {
        if (!wheel) return@LaunchedEffect
        if (thumbs.empty) thumbs.update(ctx, null)
        while (true) {
            delay(1200); val e = engine
            val now = if (e == null) runCatching { previewView.bitmap }.getOrNull()?.let { GlamEngine.Peek(it, null) } else e.peek
            if (now != null) { thumbs.update(ctx, now.b, face = now.face); delay(5000) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        val last = remember { arrayOfNulls<androidx.compose.ui.graphics.ImageBitmap>(1) }; if (hold != null) last[0] = hold
        androidx.compose.animation.AnimatedVisibility(hold != null, enter = androidx.compose.animation.EnterTransition.None, exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(240))) {
            last[0]?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
        }
        // a swipe over the picture = the next or the last filter
        if (wheel) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            var way = 0f
            detectHorizontalDragGestures(onDragStart = { way = 0f }, onDragEnd = {
                if (kotlin.math.abs(way) > 56.dp.toPx()) { val i = Filters.all.indexOfFirst { it.id == glam.filterId } + (if (way < 0) 1 else -1); Filters.all.getOrNull(i)?.let { choose(it.id) } }
            }) { _, d -> way += d }
        })
        // a tap on the picture closes the open list
        if (sheet != null) Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { sheet = null })

        // progress bar (how much of the length is used)
        if (!photo) Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
            Box(Modifier.fillMaxWidth((recordedMs / most.toFloat()).coerceIn(0f, 1f)).height(4.dp).background(CvColors.Gradient))
        }
        // top bar
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 16.dp, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CamIcon(Icons.Filled.Close, "Close") { leave() }
            Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                if (recording != null) Text(fmt(recordedMs), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, style = shade)
                else if (!photo && songs) SongPill(sound?.label, soundComes, { if (countdown == 0 && !songComes) pickSound = true }, { noSound() })
            }
            // standing or lying video
            if (recording == null && !photo) Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x55000000)).clickable { wide = !wide }.semantics { contentDescription = if (wide) "Video 16:9, change to 9:16" else "Video 9:16, change to 16:9" }, contentAlignment = Alignment.Center) {
                Text(if (wide) "16:9" else "9:16", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            } else Spacer(Modifier.size(44.dp))
        }
        // what is on: makes sure that nobody forgets it
        Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 66.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (glam.hiding) Pill("Face hidden", CvColors.Pink)
            if (voice != VoiceStyle.ORIGINAL && withAudio) Pill(if (voice == VoiceStyle.MUTE) "No sound" else "Voice: ${voice.label}", Color(0x99000000))
            // a moment later, so it does not flicker
            var hint by remember { mutableStateOf<String?>(null) }
            // colours work without a face: the hint is only for what is worn, and goes away again
            val face = glam.hiding || !glam.look.empty || !glam.jewel.empty || glam.filter.flower != null || glam.filter.glasses != null || sheet == GlamSheet.BEAUTY
            LaunchedEffect(faces, glam.hiding, face, engine) {
                hint = null
                if (engine == null || faces != 0 || !face) return@LaunchedEffect
                if (glam.hiding) { delay(500); hint = "No face found: the whole picture is hidden" } else { delay(1500); hint = "Show your face to the camera"; delay(4000); hint = null }
            }
            hint?.let { Pill(it, Color(0x99000000)) }
        }
        if (CameraInfo.line) CameraLine(info, engine, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 12.dp, top = 118.dp))
        if (sheet == null) FilterName(glam.filterId, Modifier.align(Alignment.Center).padding(bottom = 60.dp))
        // right side tools (hidden while recording and while a list is open)
        if ((recording == null || paused) && sheet == null) {
            val fx = recording == null || engine != null
            val tools = buildList<@Composable (Dp) -> Unit> {
                if (fx) {
                    add { CamTool(Icons.Filled.Face, "Beauty", it, engine != null && !glam.hiding && glam.smooth > 0f) { openSheet(GlamSheet.BEAUTY) } }
                    add { CamTool(Icons.Filled.AutoAwesome, "Glam", it, engine != null && !glam.hiding && !(glam.look.empty && glam.jewel.empty)) { openSheet(GlamSheet.GLAM) } }
                    add { CamTool(Icons.Filled.VisibilityOff, "Hide face", it, glam.hiding) { openSheet(GlamSheet.HIDE) } }
                }
                if (withAudio && !photo) add { CamTool(Icons.Filled.RecordVoiceOver, "Voice", it, voice != VoiceStyle.ORIGINAL) { openSheet(GlamSheet.VOICE) } }
                if (recording == null) add { CamTool(Icons.Filled.FlipCameraAndroid, "Flip", it) { front = !front; if (front) torch = false } }
                if (!front) add { CamTool(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, "Flash", it) { torch = !torch } }
                add { CamTool(Icons.Filled.Timer, if (timer == 0) "Timer" else "${timer}s", it) { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 } } }
            }
            // between the top bar and the groups of the filters; closer together, or without their names, where the screen is low
            BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(end = 6.dp, top = 68.dp, bottom = 206.dp), contentAlignment = Alignment.TopEnd) {
                val each = minOf(maxHeight / tools.size, 76.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) { tools.forEach { it(each) } }
            }
        }
        // countdown
        if (countdown > 0) Text("$countdown", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.Center))

        // bottom: length chips, shutter, done
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            sheet?.let { k -> if (recording == null || paused) { GlamPanel(k, glam, { change(it) }, voice, { voice = it }, { sheet = null }); Spacer(Modifier.height(14.dp)) } }
            if (wide && !photo && sheet == null && recording == null && (deviceRot == android.view.Surface.ROTATION_0 || deviceRot == android.view.Surface.ROTATION_180)) Text(
                "Turn the phone sideways for 16:9", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x88000000)).padding(horizontal = 10.dp, vertical = 4.dp)
            )
            if (recording == null && sheet == null) {
                FilterGroups(glam.filterId, { choose(it) })
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)) {
                    if (onPhoto != null) Mode("Photo", photo) { photo = true; wide = false }
                    listOf(15 to "15s", 60 to "60s", 180 to "3m").forEach { (s, l) -> Mode(l, !photo && limitSec == s) { photo = false; limitSec = s } }
                }
            }
            if (wheel) FilterWheel(glam.filterId, { choose(it) }, thumbs, if (photo) "Take a photo" else "Record", { onShutter() })
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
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
                when { finishing -> "Saving..."; taking -> "Taking the photo..."; photo -> "Tap to take a photo"; recording == null -> "Tap to record"; paused -> "Paused: tap to record more"; else -> "Tap to pause" },
                color = Color.White, fontSize = 13.sp, style = shade, modifier = Modifier.padding(top = 10.dp)
            )
        }

        if (pickSound) com.clipverse.app.feature.sounds.SoundSheet({ s, _ -> pickSound = false; SoundHub.pending = s }, { pickSound = false })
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

/** "Add sound" on top of the camera, or the name of the chosen one */
@Composable
private fun SongPill(name: String?, comes: Boolean, onPick: () -> Unit, onRemove: () -> Unit) = Row(Modifier.clip(RoundedCornerShape(19.dp)).background(Color(0x77000000)).clickable(onClick = onPick).padding(start = 13.dp, end = if (name == null) 14.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
    if (comes) androidx.compose.material3.CircularProgressIndicator(Modifier.size(15.dp), color = Color.White, strokeWidth = 2.dp) else Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(17.dp))
    Text(name ?: "Add sound", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false).padding(start = 6.dp, top = 9.dp, bottom = 9.dp))
    if (name != null) Icon(Icons.Filled.Close, "Remove the sound", tint = Color.White, modifier = Modifier.clip(CircleShape).clickable(onClick = onRemove).padding(9.dp).size(18.dp))
}

@Composable
private fun Choice(text: String, onClick: () -> Unit) = Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x26FFFFFF)).clickable(onClick = onClick).padding(vertical = 12.dp))

@Composable
private fun Pill(text: String, back: Color) = Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(back).padding(horizontal = 12.dp, vertical = 6.dp))

@Composable
private fun Mode(text: String, on: Boolean, onClick: () -> Unit) = Text(text, color = if (on) Color(0xFF17101F) else Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, style = if (on) androidx.compose.ui.text.TextStyle.Default else shade,
    modifier = Modifier.clip(RoundedCornerShape(15.dp)).background(if (on) Color.White else Color.Transparent).clickable(onClick = onClick).semantics { selected = on }.padding(horizontal = 13.dp, vertical = 5.dp))

@Composable
private fun CamIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x55000000)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

/** [high] = the room this tool has; the name is only there when it fits */
@Composable
private fun CamTool(icon: ImageVector, label: String, high: Dp, on: Boolean = false, onClick: () -> Unit) {
    val name = high >= 52.dp; val round = minOf(44.dp, if (name) high - 17.dp else high - 3.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.size(56.dp, high).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onClick)) {
        Box(Modifier.size(round).clip(CircleShape).background(if (on) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0x55000000))), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(round * .55f))
        }
        if (name) Text(label, color = Color.White, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, style = shade, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

/** Only in the test app: what the camera does, in one small line. A screen recording then shows why a picture is dark. */
@Composable private fun CameraLine(info: CameraInfo, e: GlamEngine?, m: Modifier) {
    var t by remember { mutableStateOf("") }
    LaunchedEffect(e) { var n = info.pictures; while (true) { delay(1000); val k = info.pictures; val s = e?.scene; t = "$info, ${k - n}/s" + (if (e == null) "\nno filter" else "\nlight %.1f room %.3f white %.2f face %.3f\n%.0f ms max %d".format(java.util.Locale.US, e.light, s?.room ?: 0f, s?.white ?: 0f, s?.face ?: 0f, e.cost, e.maxSide)); n = k } }
    Text(t, color = Color(0xCCFFFFFF), fontSize = 10.sp, lineHeight = 13.sp, style = shade, modifier = m)
}
