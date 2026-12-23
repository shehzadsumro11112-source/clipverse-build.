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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.SoundRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * ClipVerse "Safe music": songs everybody may use in videos (Creative Commons CC0 / CC BY, from Openverse),
 * served by ClipVerse's own server. A video made with one of these is never muted by the copyright music check.
 */
object SafeMusicApi {
    private const val BASE = "https://account.clipverse.duckdns.org/music"
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    data class Track(val id: String, val title: String, val artist: String, val url: String, val ms: Long, val license: String, val by: String) {
        fun toSound() = SoundRef(id, url, by)
    }

    class Page(val items: List<Track>, val more: Boolean)

    val moods = listOf("happy", "chill", "lofi", "romantic", "sad", "dance", "cinematic", "hip hop", "piano", "acoustic", "electronic", "rock")

    suspend fun search(q: String, page: Int = 1): Page = withContext(Dispatchers.IO) {
        val url = "$BASE/search".toHttpUrl().newBuilder().addQueryParameter("q", q).addQueryParameter("page", page.toString()).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            val j = JSONObject(r.body?.string().orEmpty().ifBlank { "{}" })
            if (!r.isSuccessful) throw IllegalStateException(j.optString("message").ifBlank { "The music library is not answering. Try again." })
            val arr = j.optJSONArray("items")
            val list = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                val o = arr!!.optJSONObject(i) ?: return@mapNotNull null
                Track(o.optString("id"), o.optString("title"), o.optString("artist"), o.optString("url"), o.optLong("ms"), o.optString("license"), o.optString("by"))
                    .takeIf { it.url.startsWith("https://") && it.id.startsWith("ov:") }
            }
            Page(list, j.optBoolean("more"))
        }
    }
}

private fun mmss(ms: Long): String = if (ms <= 0) "" else "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

/** Search + listen + pick a safe song. Full screen; only "Close" or Back closes it (a tap outside does not). */
@Composable
fun SafeMusicDialog(onPick: (SafeMusicApi.Track) -> Unit, onClose: () -> Unit, initialMood: String = "happy") {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(initialMood) }
    var tracks by remember { mutableStateOf<List<SafeMusicApi.Track>>(emptyList()) }
    var page by remember { mutableStateOf(1) }
    var more by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var aiOpen by remember { mutableStateOf(false) }
    val aiOn = rememberAiSongsOn()

    val player = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) playing = null }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { playing = null }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }

    fun load(q: String, p: Int) {
        if (p == 1) { shown = q; tracks = emptyList(); more = false }   // the chip turns pink at once
        loading = true
        error = null
        job?.cancel()
        job = scope.launch {
            try {
                val res = SafeMusicApi.search(q, p)
                tracks = if (p == 1) res.items else tracks + res.items
                more = res.more
                page = p
                if (p == 1 && res.items.isEmpty()) error = "No songs found for \"$q\". Try another word."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "The music library is not answering. Try again."
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { load(initialMood, 1) }

    fun toggle(t: SafeMusicApi.Track) {
        if (playing == t.id) { player.pause(); playing = null; return }
        player.setMediaItem(MediaItem.fromUri(t.url))
        player.prepare()
        player.play()
        playing = t.id
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = { player.pause(); onClose() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Column(
            Modifier.fillMaxSize().background(CvColors.Surface).statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // header: title + close
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("✓ Safe music", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Free to use in your videos. Never muted.", color = CvColors.TextSecondary, fontSize = 12.sp)
                }
                TextButton(onClick = { player.pause(); onClose() }) { Text("Close", color = CvColors.Pink, fontWeight = FontWeight.Bold) }
            }
            // make an own song with AI (only while the server can really make songs)
            if (aiOn) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CvColors.Gradient)
                    .clickable { player.pause(); playing = null; aiOpen = true }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("✨ Make your own song with AI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("Describe it, AI makes it. Singing or only music.", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                }
                Text("›", color = Color.White, fontSize = 24.sp)
            }
            // small search box + moods in one row
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.width(220.dp).height(38.dp).clip(RoundedCornerShape(19.dp)).background(Color(0xFF262330)).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) Text("🔍 Search songs", color = CvColors.TextSecondary, fontSize = 13.sp)
                    androidx.compose.foundation.text.BasicTextField(
                        value = query, onValueChange = { query = it.take(60) }, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = CvColors.TextPrimary, fontSize = 14.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(CvColors.Pink),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) load(query.trim(), 1) }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SafeMusicApi.moods.forEach { m ->
                        val on = shown == m
                        Text(
                            m.replaceFirstChar { it.uppercase() },
                            color = if (on) Color.White else CvColors.TextSecondary, fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .background(if (on) CvColors.Pink else Color(0xFF262330))
                                .clickable { query = ""; load(m, 1) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
            error?.let { Text(it, color = CvColors.Error, fontSize = 12.sp) }
            // the list takes all the space that is left
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(tracks, key = { it.id }) { t ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF1E1A26)).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(if (playing == t.id) CvColors.Pink else Color(0xFF2E2838)).clickable { toggle(t) },
                                contentAlignment = Alignment.Center
                            ) { Text(if (playing == t.id) "❚❚" else "▶", color = Color.White, fontSize = 12.sp) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.title, color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${t.artist} · ${mmss(t.ms)} · ${t.license}", color = CvColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { player.pause(); onPick(t) }) { Text("Use", color = CvColors.Pink, fontWeight = FontWeight.Bold) }
                        }
                    }
                    if (more && !loading) item {
                        TextButton(onClick = { load(shown, page + 1) }, modifier = Modifier.fillMaxWidth()) { Text("More songs", color = CvColors.Pink) }
                    }
                }
                if (loading) CircularProgressIndicator(color = CvColors.Pink, modifier = Modifier.align(Alignment.Center).size(28.dp))
            }
            Text("Songs from Openverse (Creative Commons). The artist's name is shown with your video.", color = CvColors.TextSecondary, fontSize = 10.sp)
        }
    }
    if (aiOpen) AiSongDialog(onUse = { t -> aiOpen = false; onPick(t) }, onClose = { aiOpen = false })
}

/**
 * Safe songs saved into the Pro editor's Music Library. Next to each file a small note (in another folder) keeps
 * which Safe music track it is, so the posted video can say "this music is Safe music" (then it is never muted).
 */
object SafeMusicFiles {
    private fun notes(ctx: android.content.Context) = java.io.File(ctx.filesDir, "music_safe").apply { mkdirs() }

    /** Downloads [t] into [dir] and remembers it. Returns the file. */
    suspend fun download(ctx: android.content.Context, dir: java.io.File, t: SafeMusicApi.Track): java.io.File {
        val clean = (t.title + " - " + t.artist).replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(60).ifBlank { "Safe music" }
        val ext = if (t.url.substringBefore('?').endsWith(".m4a")) "m4a" else "mp3"
        val f = java.io.File(dir, "$clean.$ext")
        SoundHub.download(t.url, f)
        withContext(Dispatchers.IO) {
            java.io.File(notes(ctx), f.name + ".json").writeText(JSONObject().put("id", t.id).put("url", t.url).put("by", t.by).toString())
        }
        return f
    }

    /** The Safe music sound of this file, or null when it is not Safe music. */
    fun soundOf(ctx: android.content.Context, f: java.io.File): SoundRef? = try {
        val n = java.io.File(notes(ctx), f.name + ".json")
        if (!n.isFile || f.parentFile?.name != "music") null
        else JSONObject(n.readText()).let { o -> SoundRef(o.getString("id"), o.getString("url"), o.optString("by")) }.takeIf { isSafeSoundId(it.id) }
    } catch (e: Exception) {
        null
    }
}
