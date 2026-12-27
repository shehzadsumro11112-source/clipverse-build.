package com.clipverse.app.feature.play

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.clipverse.app.R
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.CrashReport
import com.clipverse.app.feature.wish.BigButton
import com.clipverse.app.feature.wish.rememberResumed
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/* Parts that Catch It, One Roof and Living Shadow share: the camera view, players, sounds, small buttons. */

/** Shows what the engine draws. The whole picture is seen, nothing at the sides is cut off: what is seen is what is recorded. */
@Composable
internal fun PlayCamera(engine: PlayEngine<*>, front: Boolean, modifier: Modifier = Modifier, onFail: (Throwable) -> Unit) {
    val ctx = LocalContext.current; val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FIT_CENTER; setBackgroundColor(android.graphics.Color.BLACK) } }
    val main = remember { Handler(Looper.getMainLooper()) }; val fail by rememberUpdatedState(onFail)
    DisposableEffect(engine, front) {
        val future = ProcessCameraProvider.getInstance(ctx); var provider: ProcessCameraProvider? = null; var gone = false; var mine: Preview? = null
        future.addListener({
            if (!gone) try {
                val p = future.get(); provider = p
                val preview = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build().also { it.setSurfaceProvider(view.surfaceProvider) }
                p.unbindAll(); mine = preview
                val want = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA; val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                p.bindToLifecycle(owner, if (p.hasCamera(want)) want else other, UseCaseGroup.Builder().addUseCase(preview).addEffect(PlayEffect.of(engine) { why -> main.post { if (!gone) fail(why) } }).build())
            } catch (x: Exception) { CrashReport.crumb("play camera: ${x.message}"); fail(x) }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { gone = true; runCatching { mine?.let { provider?.unbind(it) } } }
    }
    AndroidView({ view }, modifier)
}

/** Asks for the camera and the microphone; [content] gets "the microphone is allowed". Without the camera it explains why it is needed. */
@Composable
internal fun NeedsCamera(why: String, onBack: () -> Unit, content: @Composable (mic: Boolean) -> Unit) {
    val ctx = LocalContext.current; fun has(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    var cam by remember { mutableStateOf(has(Manifest.permission.CAMERA)) }; var mic by remember { mutableStateOf(has(Manifest.permission.RECORD_AUDIO)) }; var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { cam = has(Manifest.permission.CAMERA); mic = has(Manifest.permission.RECORD_AUDIO); asked = true }
    val resumed = rememberResumed(); LaunchedEffect(resumed) { if (resumed) { cam = has(Manifest.permission.CAMERA); mic = has(Manifest.permission.RECORD_AUDIO) } }
    LaunchedEffect(Unit) { if (!cam || !mic) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
    if (cam) content(mic)
    else if (asked) Column(Modifier.fillMaxSize().background(CvColors.Background).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Icon(Icons.Filled.PhotoCamera, null, tint = CvColors.Pink, modifier = Modifier.size(54.dp))
        Text("ClipVerse needs the camera", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(why, color = CvColors.TextSecondary, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        BigButton("Allow the camera", null, CvColors.Gradient, Modifier.padding(top = 6.dp)) {
            ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            // the phone does not ask a third time: then only its settings help
            if (asked && !has(Manifest.permission.CAMERA)) runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        Text("Back", color = CvColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack).padding(horizontal = 22.dp, vertical = 10.dp))
    }
}

/** A video that plays again and again. */
@Composable
internal fun LoopVideo(file: File, modifier: Modifier = Modifier, loud: Boolean = true) {
    val ctx = LocalContext.current; val resumed = rememberResumed()
    val player = remember(file) { ExoPlayer.Builder(ctx).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); repeatMode = Player.REPEAT_MODE_ONE; prepare() } }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, resumed, loud) { player.volume = if (loud) 1f else 0f; player.playWhenReady = resumed }
    AndroidView({ c -> (LayoutInflater.from(c).inflate(R.layout.editor_player, null) as PlayerView) }, modifier, update = { it.player = player }, onRelease = { it.player = null })
}

/** A video that plays once, from [from] milliseconds on; the last picture stays. [onEnd] also comes when it cannot be played. */
@Composable
internal fun OnceVideo(file: File, from: Long, modifier: Modifier = Modifier, onEnd: () -> Unit) {
    val ctx = LocalContext.current; val end by rememberUpdatedState(onEnd); var said by remember(file) { mutableStateOf(false) }
    val player = remember(file) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); if (from > 0) seekTo(from); prepare(); playWhenReady = true
            addListener(object : Player.Listener {
                private fun over() { if (!said) { said = true; end() } }
                override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED) over() }
                override fun onPlayerError(e: androidx.media3.common.PlaybackException) = over()
            })
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView({ c -> (LayoutInflater.from(c).inflate(R.layout.editor_player, null) as PlayerView) }, modifier, update = { it.player = player }, onRelease = { it.player = null })
}

/** The short sounds in assets/play: from the loudspeaker while practising, and as numbers for the recording. */
internal class PlaySounds(ctx: Context) {
    private val app = ctx.applicationContext
    private val pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = HashMap<String, Int>(); private val pcm = HashMap<String, ShortArray>()
    fun load(vararg names: String) { for (n in names) if (n !in ids) runCatching { app.assets.openFd("play/$n.wav").use { ids[n] = pool.load(it, 1) } } }
    fun play(name: String, volume: Float = .8f) { ids[name]?.let { pool.play(it, volume, volume, 1, 0, 1f) } }
    @Synchronized fun pcm(name: String): ShortArray = pcm.getOrPut(name) { runCatching { app.assets.open("play/$name.wav").use { it.readBytes() } }.getOrNull()?.let { b -> val s = ByteBuffer.wrap(b, 44, b.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); ShortArray(s.remaining()).also { s.get(it) } } ?: ShortArray(0) }
    fun release() = pool.release()
}

/** a short tap that is felt in the hand; no permission is needed */
internal fun View.feel(strong: Boolean = false) { runCatching { performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP) } }

@Composable
internal fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Int = 44, onClick: () -> Unit) {
    Box(modifier.size(size.dp).clip(CircleShape).background(Color(0x73000000)).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = Color.White, modifier = Modifier.size((size * .54f).dp)) }
}

/** one line of help over the camera's picture */
@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xB3140A24)).padding(horizontal = 18.dp, vertical = 11.dp))
}

/** Sends a text (with a link) to WhatsApp; without WhatsApp the phone asks which app. */
internal fun sendText(ctx: Context, text: String, whatsapp: Boolean = true) {
    fun go(pkg: String?): Boolean {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text); if (pkg != null) i.setPackage(pkg)
        return try { ctx.startActivity(if (pkg != null) i else Intent.createChooser(i, "Send the link")); true } catch (e: ActivityNotFoundException) { false }
    }
    if (!(whatsapp && (go("com.whatsapp") || go("com.whatsapp.w4b")))) go(null)
}

/** The person's name and city, the same in all three features. */
internal class PlayMe(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("play", Context.MODE_PRIVATE)
    /** until something else is written: the name of the ClipVerse account */
    var name: String get() = p.getString("name", null) ?: runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.displayName }.getOrNull().orEmpty().trim().take(22); set(v) { p.edit().putString("name", v.take(22)).apply() }
    var city: String get() = p.getString("city", "").orEmpty(); set(v) { p.edit().putString("city", v.take(22)).apply() }
    var thing: String get() = p.getString("thing", "").orEmpty(); set(v) { p.edit().putString("thing", v).apply() }
    /** films made so far: the first ones are free of ads */
    var films: Int get() = p.getInt("films", 0); set(v) { p.edit().putInt("films", v).apply() }
}
