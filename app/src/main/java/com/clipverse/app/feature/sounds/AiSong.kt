package com.clipverse.app.feature.sounds

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.clipverse.app.core.theme.CvColors
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** True for sounds that are free to use and never muted: Safe music (Openverse), ClipVerse AI songs and ClipVerse's own beats. */
fun isSafeSoundId(id: String?): Boolean = id != null && (id.startsWith("ov:") || id.startsWith("ai:") || id.startsWith("cv:"))

/**
 * "AI song": the user describes a song (or writes lyrics) and ClipVerse's server has it made by Google's Lyria model
 * (free, with a daily limit). The result is an original song, used like a Safe music track (never muted).
 */
object AiSongApi {
    private const val BASE = "https://account.clipverse.duckdns.org/songs"
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    val styles = listOf("pop", "lofi", "romantic", "sad", "dance", "hip hop", "cinematic", "acoustic", "rock", "electronic", "qawwali", "ghazal")
    val languages = listOf("English", "Urdu", "Hindi", "Punjabi", "Arabic", "Spanish")

    class Quota(val on: Boolean, val left: Int, val perDay: Int)
    class Job(val state: String, val ahead: Int, val error: String, val track: SafeMusicApi.Track?, val lyrics: String)

    private suspend fun token(): String =
        FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token ?: throw com.clipverse.app.feature.join.JoinDoor.needed()

    private suspend fun call(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(BASE + path).header("Authorization", "Bearer ${token()}")
        if (body != null) b.post(body.toString().toRequestBody("application/json".toMediaType()))
        val r = try { client.newCall(b.build()).execute() } catch (e: java.io.IOException) { throw IllegalStateException("No internet connection. Try again.") }
        r.use {
            val j = runCatching { JSONObject(it.body?.string().orEmpty()) }.getOrDefault(JSONObject())
            if (!it.isSuccessful) throw IllegalStateException(j.optString("message").ifBlank { if (it.code == 404) "AI songs are not on the server yet." else "Something went wrong (${it.code}). Try again." })
            j
        }
    }

    @Volatile var knownOn = false
        private set
    @Volatile private var checkedAt = 0L

    /**
     * Does the AI song maker work right now? The server decides (making songs costs money there), so it can be switched
     * on or off later without an app update. No answer = off. Asked again after 5 minutes.
     */
    suspend fun isOn(): Boolean {
        if (checkedAt > 0 && System.currentTimeMillis() - checkedAt < 5 * 60_000L) return knownOn
        val answer = withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url("$BASE/on").build()).execute().use { r ->
                    r.isSuccessful && JSONObject(r.body?.string().orEmpty()).optBoolean("on")
                }
            }.getOrNull()
        }
        if (answer != null) checkedAt = System.currentTimeMillis()
        knownOn = answer ?: false
        return knownOn
    }

    suspend fun quota(): Quota = call("/quota").let { Quota(it.optBoolean("on"), it.optInt("left"), it.optInt("perDay", 10)) }

    suspend fun make(about: String, style: String, language: String, vocals: Boolean, lyrics: String, full: Boolean): Pair<String, Int> =
        call("/make", JSONObject().put("about", about).put("style", style).put("language", language).put("vocals", vocals)
            .put("lyrics", lyrics).put("length", if (full) "full" else "short")).let { it.getString("id") to it.optInt("left") }

    suspend fun job(id: String): Job = call("/job/$id").let { j ->
        val s = j.optJSONObject("song")
        Job(j.optString("state"), j.optInt("ahead"), j.optString("error"),
            s?.let { o -> SafeMusicApi.Track(o.optString("id"), o.optString("title"), o.optString("artist"), o.optString("url"), o.optLong("ms"), o.optString("license"), o.optString("by")) }
                ?.takeIf { it.id.startsWith("ai:") && it.url.startsWith("https://") },
            s?.optString("lyrics").orEmpty())
    }

    suspend fun keep(id: String) { runCatching { call("/${id.removePrefix("ai:")}/keep", JSONObject()) } }
}

/** True while the AI song maker works (then the AI song button and labels are shown). */
@Composable
fun rememberAiSongsOn(): Boolean {
    var on by remember { mutableStateOf(AiSongApi.knownOn) }
    LaunchedEffect(Unit) { on = AiSongApi.isOn() }
    return on
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (on) Color.White else CvColors.TextSecondary, fontSize = 13.sp,
        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) CvColors.Pink else Color(0xFF262330))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/** Make an AI song: describe it, wait about a minute, listen, use it. Only "Close" or Back closes it. */
@Composable
fun AiSongDialog(onUse: (SafeMusicApi.Track) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var about by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("pop") }
    var language by remember { mutableStateOf("English") }
    var vocals by remember { mutableStateOf(true) }
    var lyrics by remember { mutableStateOf("") }
    var full by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("form") }          // form | making | done
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var left by remember { mutableStateOf<Int?>(null) }
    var perDay by remember { mutableStateOf(10) }
    var song by remember { mutableStateOf<SafeMusicApi.Track?>(null) }
    var songLyrics by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }

    val player = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) playing = false }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { playing = false }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    LaunchedEffect(Unit) {
        try { AiSongApi.quota().let { left = if (it.on) it.left else 0; perDay = it.perDay; if (!it.on) error = "AI songs are not switched on yet. Try again later." } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message }
    }

    fun make() {
        error = null
        phase = "making"
        status = "Sending..."
        scope.launch {
            try {
                val (id, l) = AiSongApi.make(about.trim(), style, language, vocals, if (vocals) lyrics.trim() else "", full)
                left = l
                val start = System.currentTimeMillis()
                while (true) {
                    delay(3000)
                    val j = AiSongApi.job(id)
                    when (j.state) {
                        "queued" -> status = if (j.ahead > 0) "Waiting in line (${j.ahead} ahead)..." else "Starting..."
                        "running" -> status = "Making your song... (${(System.currentTimeMillis() - start) / 1000} s)"
                        "done" -> { song = j.track; songLyrics = j.lyrics; phase = if (j.track != null) "done" else "form"; if (j.track == null) error = "The song could not be loaded. Try again."; break }
                        else -> { error = j.error.ifBlank { "The AI could not make this song. Try again." }; phase = "form"; runCatching { left = AiSongApi.quota().left }; break }
                    }
                    if (System.currentTimeMillis() - start > 6 * 60_000L) { error = "This is taking too long. Try again later."; phase = "form"; break }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Something went wrong. Try again."
                phase = "form"
            }
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (phase != "making") { player.pause(); onClose() } },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        com.clipverse.app.core.ui.WholeScreen()
        Column(
            Modifier.fillMaxSize().background(CvColors.Surface).statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("✨ AI song", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(left?.let { "Your own original song. Free: $it of $perDay left today." } ?: "Your own original song, made by AI.",
                        color = CvColors.TextSecondary, fontSize = 12.sp)
                }
                TextButton(onClick = { player.pause(); onClose() }) { Text("Close", color = CvColors.Pink, fontWeight = FontWeight.Bold) }
            }
            error?.let { Text(it, color = CvColors.Error, fontSize = 13.sp) }

            when (phase) {
                "making" -> Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(color = CvColors.Pink, modifier = Modifier.size(42.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(status, color = CvColors.TextPrimary, fontSize = 15.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Text(if (full) "A full song takes 1-3 minutes." else "This takes about a minute.", color = CvColors.TextSecondary, fontSize = 12.sp)
                }
                "done" -> {
                    val s = song!!
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF1E1A26)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(if (playing) CvColors.Pink else Color(0xFF2E2838)).clickable {
                                if (playing) { player.pause(); playing = false } else {
                                    if (player.currentMediaItem == null) { player.setMediaItem(MediaItem.fromUri(s.url)); player.prepare() }
                                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                                    player.play(); playing = true
                                }
                            },
                            contentAlignment = Alignment.Center
                        ) { Text(if (playing) "❚❚" else "▶", color = Color.White, fontSize = 16.sp) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            Text("ClipVerse AI · " + if (s.ms > 0) "%d:%02d".format(s.ms / 60000, (s.ms / 1000) % 60) else "", color = CvColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        if (songLyrics.isNotBlank()) Text(songLyrics, color = CvColors.TextSecondary, fontSize = 13.sp,
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Make another", color = CvColors.TextPrimary, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Color(0xFF262330))
                                .clickable { player.stop(); player.clearMediaItems(); playing = false; song = null; phase = "form" }.padding(vertical = 12.dp))
                        Text("Use this song", color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(CvColors.Pink)
                                .clickable { player.pause(); scope.launch { AiSongApi.keep(s.id); onUse(s) } }.padding(vertical = 12.dp))
                    }
                }
                else -> {
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val fieldColors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = CvColors.TextPrimary, unfocusedTextColor = CvColors.TextPrimary,
                            focusedBorderColor = CvColors.Pink, unfocusedBorderColor = CvColors.Outline, cursorColor = CvColors.Pink,
                            focusedLabelColor = CvColors.Pink, unfocusedLabelColor = CvColors.TextSecondary
                        )
                        OutlinedTextField(
                            value = about, onValueChange = { about = it.take(200) }, label = { Text("What is the song about?") },
                            placeholder = { Text("e.g. a trip with friends, my mother, rainy night", color = CvColors.TextSecondary) },
                            colors = fieldColors, modifier = Modifier.fillMaxWidth(), maxLines = 3
                        )
                        Text("Style", color = CvColors.TextSecondary, fontSize = 12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AiSongApi.styles.forEach { s -> Chip(s.replaceFirstChar { it.uppercase() }, style == s) { style = s } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("🎤 With singing", vocals) { vocals = true }
                            Chip("🎵 Only music", !vocals) { vocals = false }
                        }
                        if (vocals) {
                            Text("Language", color = CvColors.TextSecondary, fontSize = 12.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AiSongApi.languages.forEach { l -> Chip(l, language == l) { language = l } }
                            }
                            OutlinedTextField(
                                value = lyrics, onValueChange = { lyrics = it.take(1500) }, label = { Text("Your lyrics (optional)") },
                                placeholder = { Text("Leave empty and AI writes the words", color = CvColors.TextSecondary) },
                                colors = fieldColors, modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp), maxLines = 8
                            )
                        }
                        Text("Length", color = CvColors.TextSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("30 seconds", !full) { full = false }
                            Chip("Full song", full) { full = true }
                        }
                        Text("No names of real singers or famous songs. The song is new and yours to use in ClipVerse videos.",
                            color = CvColors.TextSecondary, fontSize = 11.sp)
                    }
                    val canMake = (about.isNotBlank() || (vocals && lyrics.isNotBlank())) && left != 0
                    Text(
                        if (left == 0) "No free songs left today" else "✨ Make my song",
                        color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                            .background(if (canMake) CvColors.Pink else Color(0xFF3A3346))
                            .clickable(enabled = canMake) { make() }.padding(vertical = 14.dp)
                    )
                }
            }
        }
    }
}
