package com.clipverse.app.feature.proeditor

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.widget.Toast
import com.clipverse.app.core.util.ClipPlayer
import com.clipverse.app.core.util.ElevenLabsApi
import com.clipverse.app.core.util.ElevenLabsKey
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

// ---------------------------------------------------------------------------------------------
// Text to Speech (CapCut style): text box, voice cards, "Next" generates the voice.
// The generated sound becomes its OWN audio track on the timeline (a normal AudioItem), never a compound clip.
// ---------------------------------------------------------------------------------------------

private val TtsBg = Color(0xFF0E0E16)
private val TtsCard = Color(0xFF1B1B27)
private val TtsCardLine = Color(0xFF2E2E42)
private val TtsAccent = Color(0xFF7C5CFF)
private val TtsBlue = Color(0xFF3B82F6)
private val TtsMuted = Color(0xFF9A9AAE)
private val TtsGradient = Brush.horizontalGradient(listOf(TtsAccent, TtsBlue))

const val TTS_MAX_CHARS = 1000

/** One voice card. The phone's engine has no studio voices, so each card = a different installed voice (when the phone has several) + its own pitch and speed. */
data class TtsVoice(
    val name: String, val pitch: Float, val rate: Float, val top: Color, val bottom: Color,
    /** ElevenLabs voice id. Set = this card uses ElevenLabs (when the user saved a key), null = the phone's own engine. */
    val elevenId: String? = null
)

val TtsVoices: List<TtsVoice> = listOf(
    TtsVoice("Dream", 1.15f, 0.95f, Color(0xFF8E6BFF), Color(0xFFFF7AC8), elevenId = ElevenLabsApi.VOICE_RACHEL),   // Dream = Rachel
    TtsVoice("Smooth", 0.95f, 0.90f, Color(0xFF4F8BFF), Color(0xFF7C5CFF)),
    TtsVoice("Adam", 0.85f, 1.00f, Color(0xFF2FB6A5), Color(0xFF3B82F6), elevenId = ElevenLabsApi.VOICE_ADAM),      // Adam = Adam
    TtsVoice("Liam", 1.00f, 1.08f, Color(0xFFFFA24C), Color(0xFFFF5C7A), elevenId = ElevenLabsApi.VOICE_LIAM),      // Liam = Liam
    TtsVoice("Elegant", 1.08f, 0.88f, Color(0xFFB68CFF), Color(0xFF5B55E6)),
    TtsVoice("Warm", 0.95f, 0.95f, Color(0xFFFFB86B), Color(0xFFE5645A)),
    TtsVoice("Cheerful", 1.28f, 1.12f, Color(0xFFFFD84D), Color(0xFFFF8A3D)),
    TtsVoice("Deep", 0.68f, 0.90f, Color(0xFF3A3F63), Color(0xFF7C5CFF))
)

private val TtsLanguages = listOf("English" to "en-US", "Urdu" to "ur-PK", "Hindi" to "hi-IN")

// ------------------------------------------------------------------ engine helpers

internal object TtsEngineUtil {

    /** Sets language, the installed voice for card [index], pitch and speed. Returns an error text, or null when all is fine. */
    fun apply(e: TextToSpeech, localeTag: String, voice: TtsVoice, index: Int): String? {
        val loc = Locale.forLanguageTag(localeTag)
        if (e.isLanguageAvailable(loc) < TextToSpeech.LANG_AVAILABLE) {
            return "This voice (${loc.displayLanguage}) is not installed on this phone. Install it in Settings > Text-to-speech."
        }
        e.setLanguage(loc)
        pickInstalledVoice(e, loc, index)?.let { v -> try { e.setVoice(v) } catch (_: Exception) {} }
        e.setPitch(voice.pitch)
        e.setSpeechRate(voice.rate)
        return null
    }

    /** The installed offline voices of this language, in a fixed order; card number [index] gets the [index]-th one (wraps around). */
    private fun pickInstalledVoice(e: TextToSpeech, loc: Locale, index: Int): Voice? {
        val all = (try { e.voices } catch (_: Exception) { null }) ?: return null
        val list = all.filter {
            it.locale.language == loc.language &&
                !it.isNetworkConnectionRequired &&
                it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        }.sortedBy { it.name }
        if (list.isEmpty()) return null
        val sameCountry = list.filter { it.locale.country == loc.country }.ifEmpty { list }
        return sameCountry[index % sameCountry.size]
    }

    /** Speaks [text] into a wav file. Returns null when it worked, else an error text. */
    suspend fun synthesize(ctx: Context, text: String, localeTag: String, voice: TtsVoice, index: Int, out: File): String? {
        // "" = it worked. null from withTimeoutOrNull = it took too long.
        val result = withTimeoutOrNull(90_000L) {
            suspendCancellableCoroutine<String> { cont ->
                var engine: TextToSpeech? = null
                fun finish(msg: String?) {
                    try { engine?.shutdown() } catch (_: Exception) {}
                    if (cont.isActive) cont.resume(msg ?: "")
                }
                engine = TextToSpeech(ctx.applicationContext) { status ->
                    val e = engine
                    if (status != TextToSpeech.SUCCESS || e == null) {
                        finish("The phone's text-to-speech engine is not available."); return@TextToSpeech
                    }
                    val err = apply(e, localeTag, voice, index)
                    if (err != null) { finish(err); return@TextToSpeech }
                    e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { finish(null) }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { finish("The voice could not be created.") }
                    })
                    val r = e.synthesizeToFile(text, null, out, "clipverse_tts")
                    if (r != TextToSpeech.SUCCESS) finish("The voice could not be created.")
                }
                cont.invokeOnCancellation { try { engine?.shutdown() } catch (_: Exception) {} }
            }
        }
        return when (result) {
            null -> "The voice took too long. Try a shorter text."
            "" -> null
            else -> result
        }
    }
}

/** Plays a short sample of a voice card (the little play button). */
class TtsPreviewer(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null

    /** Called on the main thread with the card index that is playing, or -1 when nothing plays. */
    var onPlaying: (Int) -> Unit = {}
    private var current = -1
    private val clip = ClipPlayer()   // ElevenLabs samples are mp3 files

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) { main.post { current = -1; onPlaying(-1) } }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) { main.post { current = -1; onPlaying(-1) } }
        override fun onStop(utteranceId: String?, interrupted: Boolean) { main.post { current = -1; onPlaying(-1) } }
    }

    /** Tap again on the playing card = stop. */
    fun toggle(index: Int, text: String, localeTag: String, onError: (String) -> Unit) {
        if (current == index) { stop(); return }
        stop()
        val run = {
            val e = engine
            if (e != null) {
                val err = TtsEngineUtil.apply(e, localeTag, TtsVoices[index], index)
                if (err != null) onError(err) else {
                    current = index; onPlaying(index)
                    e.speak(text, TextToSpeech.QUEUE_FLUSH, null, "cv_preview")
                }
            }
        }
        if (ready) { run(); return }
        pending = run
        if (engine == null) {
            engine = TextToSpeech(app) { status ->
                main.post {
                    if (status == TextToSpeech.SUCCESS) {
                        ready = true
                        engine?.setOnUtteranceProgressListener(listener)
                        pending?.invoke()
                    } else onError("The phone's text-to-speech engine is not available.")
                    pending = null
                }
            }
        }
    }

    /** Plays a ready sound file (an ElevenLabs sample) for card [index]. */
    fun playFile(index: Int, file: java.io.File, onError: (String) -> Unit) {
        stop()
        current = index; onPlaying(index)
        clip.play(
            file,
            onDone = { current = -1; onPlaying(-1) },
            onError = { current = -1; onPlaying(-1); onError("The sound could not be played.") }
        )
    }

    fun stop() {
        pending = null
        clip.stop()
        try { engine?.stop() } catch (_: Exception) {}
        if (current != -1) { current = -1; onPlaying(-1) }
    }

    fun release() {
        pending = null
        clip.stop()
        try { engine?.stop(); engine?.shutdown() } catch (_: Exception) {}
        engine = null; ready = false; current = -1
    }
}

// ------------------------------------------------------------------ screen

/**
 * Full-screen "Text to Speech" page.
 * [onGenerate] is called with the text, the language tag and the voice card number when the user taps Next.
 * While [busy] is true the page shows "Generating voice..." and cannot be closed.
 */
@Composable
fun TextToSpeechScreen(
    busy: Boolean,
    onClose: () -> Unit,
    onGenerate: (text: String, localeTag: String, voiceIndex: Int) -> Unit
) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var lang by rememberSaveable { mutableIntStateOf(0) }
    var playing by remember { mutableIntStateOf(-1) }
    val scope = rememberCoroutineScope()
    val fetchJob = remember { arrayOfNulls<Job>(1) }   // an ElevenLabs sample that is still being fetched

    val previewer = remember { TtsPreviewer(context).also { it.onPlaying = { i -> playing = i } } }
    DisposableEffect(Unit) { onDispose { fetchJob[0]?.cancel(); previewer.release() } }

    // the ElevenLabs key can be typed right here too (same place on the phone as Settings), so Dream / Adam / Liam never
    // silently fall back to the phone voice
    var hasKey by remember { mutableStateOf(ElevenLabsKey.get(context) != null) }
    var keyBox by remember { mutableStateOf("") }
    var editKey by remember { mutableStateOf(false) }
    val needsKey = TtsVoices.getOrNull(selected)?.elevenId != null
    val canNext = text.isNotBlank() && !busy
    fun next() {
        if (!canNext) return
        if (needsKey && !hasKey) {
            Toast.makeText(context, "Dream, Adam and Liam are ElevenLabs voices: paste your ElevenLabs API key below first.", Toast.LENGTH_LONG).show()
            editKey = true
            return
        }
        previewer.stop()
        onGenerate(text.trim(), TtsLanguages[lang].second, selected)
    }

    Dialog(
        onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)
    ) {
        Box(Modifier.fillMaxSize().background(TtsBg)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // ---- top bar: back, title, Next
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable(enabled = !busy) { onClose() },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                    Text(
                        "Text to Speech", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
                    )
                    Box(
                        Modifier
                            .alpha(if (canNext) 1f else 0.4f)
                            .clip(RoundedCornerShape(50))
                            .background(TtsGradient)
                            .clickable(enabled = canNext) { next() }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("Next", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                    // ---- big text box + counter
                    Column(
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(TtsCard)
                            .border(1.dp, TtsCardLine, RoundedCornerShape(18.dp))
                    ) {
                        TextField(
                            value = text,
                            onValueChange = { text = it.take(TTS_MAX_CHARS) },
                            placeholder = { Text("Enter text for text-to-speech", color = TtsMuted, fontSize = 16.sp) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 170.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 17.sp),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                cursorColor = TtsAccent
                            ),
                            enabled = !busy
                        )
                        Text(
                            "${text.length}/$TTS_MAX_CHARS", color = TtsMuted, fontSize = 12.sp,
                            textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(end = 14.dp, bottom = 10.dp)
                        )
                    }
                    if (text.isBlank()) {
                        Text(
                            "No text yet, text will be shown here", color = TtsMuted, fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                        )
                    }

                    // ---- Voice
                    Text(
                        "Voice", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 10.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(TtsVoices.size) { i ->
                            VoiceCard(
                                voice = TtsVoices[i], selected = selected == i, playing = playing == i,
                                onSelect = { selected = i },
                                onPlay = {
                                    selected = i
                                    val v = TtsVoices[i]
                                    val code = TtsLanguages[lang].second
                                    val key = if (v.elevenId != null) ElevenLabsKey.get(context) else null
                                    if (v.elevenId != null && key != null) {
                                        // ElevenLabs card: a short fixed sample (so it costs credits only once per voice + language)
                                        if (playing == i) {
                                            fetchJob[0]?.cancel(); previewer.stop(); playing = -1
                                        } else {
                                            fetchJob[0]?.cancel(); previewer.stop(); playing = i
                                            fetchJob[0] = scope.launch {
                                                val file = java.io.File(context.cacheDir, "el_${v.elevenId}_${ElevenLabsApi.modelFor(code)}.mp3")
                                                if (!file.exists() || file.length() < 500L) {
                                                    val err = ElevenLabsApi.speak(key, v.elevenId, ElevenLabsApi.TEST_TEXT, code, file)
                                                    if (err != null) {
                                                        playing = -1
                                                        Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                                        return@launch
                                                    }
                                                }
                                                previewer.playFile(i, file) { msg ->
                                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    } else {
                                        if (v.elevenId != null) {
                                            Toast.makeText(
                                                context,
                                                "No ElevenLabs key yet. Add it in Profile > menu > Settings. Playing the phone voice.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                        val sample = text.trim().ifEmpty { "Hi, welcome to ClipVerse" }.take(200)
                                        previewer.toggle(i, sample, code) { msg ->
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            )
                        }
                    }

                    // ---- Language
                    Text(
                        "Language", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 10.dp)
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TtsLanguages.forEachIndexed { i, (label, _) ->
                            Text(
                                label, color = Color.White, fontSize = 14.sp,
                                fontWeight = if (lang == i) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (lang == i) TtsAccent else Color(0xFF34344A))
                                    .clickable { previewer.stop(); lang = i }
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            )
                        }
                    }
                    // ---- ElevenLabs key (only for the ElevenLabs cards)
                    if (needsKey) {
                        Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(TtsCard).border(1.dp, if (!hasKey) TtsAccent else TtsCardLine, RoundedCornerShape(14.dp)).padding(12.dp)
                        ) {
                            Text("ElevenLabs API key", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (hasKey && !editKey) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val k = ElevenLabsKey.get(context).orEmpty()
                                    Text("Saved …${k.takeLast(4)} ✓  (Dream / Adam / Liam use ElevenLabs)", color = Color(0xFF5CFF8A), fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Text("Change", color = TtsAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { keyBox = ""; editKey = true }.padding(6.dp))
                                }
                            } else {
                                Text("Paste your own key (saved only on this phone).", color = TtsMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextField(
                                        value = keyBox, onValueChange = { keyBox = it.trim() }, singleLine = true,
                                        placeholder = { Text("sk_...", color = TtsMuted) },
                                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Save", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (keyBox.length >= 10) TtsAccent else Color(0xFF34344A))
                                            .clickable(enabled = keyBox.length >= 10) {
                                                if (ElevenLabsKey.set(context, keyBox)) {
                                                    hasKey = true; editKey = false; keyBox = ""
                                                    Toast.makeText(context, "ElevenLabs key saved", Toast.LENGTH_SHORT).show()
                                                } else Toast.makeText(context, "The key could not be saved", Toast.LENGTH_SHORT).show()
                                            }.padding(horizontal = 16.dp, vertical = 12.dp)
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        if (needsKey) "Dream, Adam and Liam = ElevenLabs AI voices (internet). The other cards use the phone's voices. The voice is added as its own audio track."
                        else "Uses the voices installed on your phone. The voice is added as its own audio track.",
                        color = TtsMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                }
            }

            // ---- loading
            if (busy) {
                Box(
                    Modifier.fillMaxSize().background(Color(0xCC000000))
                        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = TtsAccent)
                        Spacer(Modifier.size(14.dp))
                        Text("Generating voice...", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceCard(voice: TtsVoice, selected: Boolean, playing: Boolean, onSelect: () -> Unit, onPlay: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .width(92.dp)
            .clip(shape)
            .background(TtsCard)
            .border(if (selected) 2.dp else 1.dp, if (selected) TtsAccent else TtsCardLine, shape)
            .clickable(onClick = onSelect)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(60.dp)) {
            Box(
                Modifier.fillMaxSize().clip(CircleShape).background(Brush.verticalGradient(listOf(voice.top, voice.bottom))),
                contentAlignment = Alignment.Center
            ) { Text(voice.name.take(1), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (playing) TtsAccent else Color(0xCC000000))
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) { Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, "Preview ${voice.name}", tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            voice.name, color = if (selected) Color.White else Color(0xFFB8B8CC), fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (voice.elevenId != null) Text("ElevenLabs", color = TtsMuted, fontSize = 9.sp, maxLines = 1)
    }
}
