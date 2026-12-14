package com.clipverse.app.studio

import android.app.AlertDialog
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.text.InputFilter
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.core.util.ElevenLabsApi
import com.clipverse.app.feature.proeditor.AiServer
import com.clipverse.app.feature.proeditor.CaptionLang
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.proeditor.MusicLibrary
import com.clipverse.app.feature.proeditor.SegmentCut
import com.clipverse.app.feature.proeditor.ServerCaptionProvider
import com.clipverse.app.feature.proeditor.SoundFx
import com.clipverse.app.feature.proeditor.TtsEngineUtil
import com.clipverse.app.feature.proeditor.TtsPreviewer
import com.clipverse.app.feature.proeditor.TtsVoices
import com.clipverse.app.feature.proeditor.captionStyles
import java.io.File
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* The AI and audio tools of the app (captions, translate, voices, AI Dub, sound effects, music) on the Studio timeline. */

private val VOICE_LANGUAGES = arrayOf("English" to "en-US", "Urdu" to "ur-PK", "Hindi" to "hi-IN")
private val TRANSLATE_TO = arrayOf("English", "Urdu", "Roman Urdu", "Hindi", "Arabic", "Punjabi", "Bengali", "Turkish",
    "Spanish", "French", "Indonesian", "Persian")

internal fun StudioActivity.aiMenu(index: Int) {
    when (AI_MENU[index]) {
        "Auto Captions" -> autoCaptions()
        "Auto Lyrics (song)" -> autoCaptions(SOUND_OF_TRACKS, "Auto Lyrics")
        "Translate Captions" -> translateCaptions()
        "Text to Speech" -> textToSpeech()
        "AI Dub" -> aiDub()
        "Sound Effects" -> soundEffects()
        "Music Library" -> musicLibrary()
        "Music from a Video (Gallery)" -> extractMusic()
        "AI Voice Tools" -> voiceTools()
        else -> textStylePicker()
    }
}

val AI_MENU = arrayOf("Auto Captions", "Auto Lyrics (song)", "Translate Captions", "Text to Speech", "AI Dub", "Sound Effects",
    "Music Library", "Music from a Video (Gallery)", "AI Voice Tools", "Text Styles")

internal fun studioFolder(context: Context, name: String) = File(context.filesDir, "studio/$name").apply { mkdirs() }

/** A waiting window with Cancel around slow work. [work] can change the message with the function it gets. */
internal fun StudioActivity.busy(title: String, work: suspend ((String) -> Unit) -> Unit) {
    stopAll()
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(24), dp(12), dp(24), dp(4))
    val spinner = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
    spinner.isIndeterminate = true
    val status = TextView(this)
    status.textSize = 12f
    status.text = "Please wait…"
    box.addView(spinner)
    box.addView(status)
    val dialog = AlertDialog.Builder(this).setTitle(title).setView(box).setNegativeButton("Cancel", null).create()
    dialog.setCancelable(false)
    dialog.show()
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    val job = jobs.launch {
        try {
            work { text -> handler.post { status.text = text } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isDestroyed) message(title, e.message ?: "It did not work. Please try again.")
        } finally {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (!isDestroyed) dialog.dismiss()
        }
    }
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel() }
}

internal fun StudioActivity.list(title: String, names: Array<String>, pick: (Int) -> Unit) {
    AlertDialog.Builder(this).setTitle(title).setItems(names) { _, i -> pick(i) }.setNegativeButton("Cancel", null).show()
}

/** Buttons in rows of [perRow], one of them selected. */
internal fun Form.grid(names: Array<String>, selected: Int, perRow: Int, onPick: (Int) -> Unit) {
    val rows = ArrayList<LinearLayout>()
    for (from in names.indices step perRow) {
        val part = names.copyOfRange(from, Math.min(names.size, from + perRow))
        choices(part, selected - from) { i ->
            for (other in rows) if (other !== rows[from / perRow]) {
                for (j in 0 until other.childCount) other.getChildAt(j).isSelected = false
            }
            onPick(from + i)
        }
        rows.add(box.getChildAt(box.childCount - 1) as LinearLayout)
    }
}

internal fun StudioActivity.sheet(title: String, action: String, form: Form, onAction: () -> Unit) {
    val scroll = ScrollView(this)
    scroll.addView(form.box)
    AlertDialog.Builder(this).setTitle(title).setView(scroll)
        .setPositiveButton(action) { _, _ -> onAction() }
        .setNegativeButton("Cancel", null).show()
}

// ---------- auto captions ----------

/** The language the captions are in now, for the voice of AI Dub. */
private fun StudioActivity.captionPrefs() = getSharedPreferences("studio_captions", Context.MODE_PRIVATE)

/** [startSource] chooses what is listened to first; Auto Lyrics starts with the music tracks. */
internal fun StudioActivity.autoCaptions(startSource: Int = SOUND_OF_VIDEO, title: String = "Auto Captions") {
    if (project.length() <= 0f) {
        toast("Add a video first")
        return
    }
    val languages = arrayOf(CaptionLang.URDU, CaptionLang.ROMAN_URDU, CaptionLang.ENGLISH)
    val sources = intArrayOf(SOUND_OF_VIDEO, SOUND_OF_TRACKS, SOUND_OF_ALL)
    val words = intArrayOf(2, 3, 4, 6)
    var language = 0
    var source = Math.max(0, sources.indexOf(startSource))
    var perGroup = 1
    var highlight = 0          // 0 colour, 1 pop (the spoken word grows), 2 off
    var look = 1
    var font = NASTALEEQ       // Urdu is first, so Nastaleeq
    var fontChosen = false
    val form = Form(this)
    lateinit var fontButton: android.widget.TextView
    form.label("Language")
    form.choices(languages.map { it.label }.toTypedArray(), language) {
        language = it
        // Urdu letters look right in Nastaleeq; the others stay in the normal font unless a font was chosen
        if (!fontChosen) {
            font = if (languages[it] == CaptionLang.URDU) NASTALEEQ else "Sans"
            fontButton.text = "Font: " + Fonts.label(font) + "  ▸"
        }
    }
    form.label("Listen to")
    form.choices(arrayOf("Video sound", "Audio tracks (music)", "Everything"), source) { source = it }
    form.label("Words in one caption")
    form.choices(words.map { it.toString() }.toTypedArray(), perGroup) { perGroup = it }
    form.label("The spoken word")
    form.choices(arrayOf("Colour", "Pop (grows)", "Off"), highlight) { highlight = it }
    form.label("Font")
    fontButton = form.button("Font: " + Fonts.label(font) + "  ▸") {
        fontPicker(font) { picked ->
            font = picked
            fontChosen = true
            fontButton.text = "Font: " + Fonts.label(font) + "  ▸"
        }
    }
    form.label("Style")
    form.grid(captionStyles.map { it.name }.toTypedArray(), look, 3) { look = it }
    sheet(title, if (title == "Auto Captions") "Make Captions" else "Make Lyrics", form) {
        makeCaptions(languages[language], sources[source], words[perGroup], highlight != 2, captionStyles[look].name, font, highlight == 1)
    }
}

private fun StudioActivity.makeCaptions(lang: CaptionLang, source: Int, perGroup: Int, highlight: Boolean, look: String,
    font: String = "Sans", pop: Boolean = false) {
    // the same rule as the other editor: free plan = 1 auto caption a day
    val usage = getSharedPreferences("caption_usage", Context.MODE_PRIVATE)
    val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
    if (!ProAccess.isPaidPro && usage.getString("day", "") == today && usage.getInt("n", 0) >= 1) {
        message("Auto Captions", "Free plan: 1 Auto Caption per day. Go Pro for unlimited.")
        return
    }
    val scene = speechScene(project.scene(false), source)
    if (scene.clips.isEmpty()) {
        message("Auto Captions", "There is no clip to listen to. Try another \"Listen to\" choice.")
        return
    }
    val app = applicationContext
    busy("Auto Captions") { status ->
        val server = ServerCaptionProvider(app, ExportManager(app))
        val heard = ArrayList<Spoken>()
        val pieces = speechRanges(scene.length())
        for ((n, piece) in pieces.withIndex()) {
            val part = if (pieces.size > 1) " (part ${n + 1} of ${pieces.size})" else ""
            status("Preparing the sound$part…")
            val file = File(studioCache(app), "speech_${System.currentTimeMillis()}.m4a")
            try {
                val sound = withContext(Dispatchers.IO) { writeSpeech(app, scene, piece.first, piece.second, file) { ensureActive() } }
                if (!sound) continue
                status("Writing ${lang.label} captions$part… this can take a minute")
                for (line in server.transcribeFile(file, lang)) {
                    heard.add(Spoken(line.text, piece.first + line.startMs / 1000f, piece.first + line.endMs / 1000f, line.isWord))
                }
            } finally {
                file.delete()
            }
        }
        val captions = captionGroups(heard, perGroup)
        if (captions.isEmpty()) throw IllegalStateException("No speech was found.")
        val before = project.state()
        val track = project.putCaptions(captions, look, highlight, font = font, pop = pop)
        if (track < 0) throw IllegalStateException("No video track has room for the captions. Free one track (T1 is best).")
        project.remember(before)
        usage.edit().putString("day", today).putInt("n", (if (usage.getString("day", "") == today) usage.getInt("n", 0) else 0) + 1).apply()
        captionPrefs().edit().putString("language", lang.label).apply()
        timeline.playhead = captions.first().start
        // selecting one scrolls the timeline to the caption track, which may be out of sight
        timeline.selectedId = project.captionClips().firstOrNull { it.track == track }?.id ?: -1
        changed()
        toast("${captions.size} captions added to " + TRACK_NAMES[track])
    }
}

/** Mixes [from]..[to] of the timeline into a small mono AAC file for the server. False when it is all silent. */
internal fun writeSpeech(context: Context, scene: Scene, from: Float, to: Float, file: File, check: () -> Unit): Boolean {
    for (clip in scene.clips) scene.assets[clip.assetId]?.let { AudioCache.prepare(context, it) }
    val format = MediaFormat.createAudioFormat("audio/mp4a-latm", SAMPLE_RATE, 1)
    format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
    format.setInteger(MediaFormat.KEY_BIT_RATE, 64000)
    format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
    val codec = MediaCodec.createEncoderByType("audio/mp4a-latm")
    val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var loud = false
    var started = false
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val first = Math.round(from.toDouble() * SAMPLE_RATE)
        val total = Math.round(to.toDouble() * SAMPLE_RATE) - first
        val stereo = ShortArray(2048)
        val mono = ShortArray(1024)
        val acc = FloatArray(2048)
        val dsp = HashMap<Int, ClipDsp>()
        val info = MediaCodec.BufferInfo()
        var done = 0L
        var inputDone = false
        var track = -1
        var idle = 0
        while (idle < 500) {
            check()
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(10000)
                if (index >= 0) {
                    val buffer = codec.getInputBuffer(index) ?: break
                    buffer.clear()
                    val count = Math.min(1024L, total - done).toInt()
                    val timeUs = done * 1000000L / SAMPLE_RATE
                    if (count <= 0) {
                        codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        mixAudio(scene, AudioCache.lookup(scene), first + done, stereo, count, acc, dsp)
                        for (i in 0 until count) {
                            mono[i] = ((stereo[i * 2] + stereo[i * 2 + 1]) / 2).toShort()
                            if (mono[i] > 200 || mono[i] < -200) loud = true
                        }
                        buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(mono, 0, count)
                        codec.queueInputBuffer(index, 0, count * 2, timeUs, 0)
                        done += count
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, 10000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
                started = true
            } else if (index >= 0) {
                idle = 0
                val buffer = codec.getOutputBuffer(index)
                if (started && buffer != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    muxer.writeSampleData(track, buffer, info)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            } else if (inputDone) idle++
        }
    } finally {
        runCatching { codec.release() }
        runCatching { if (started) muxer.stop() }
        runCatching { muxer.release() }
    }
    return loud && started
}

// ---------- translate ----------

internal fun StudioActivity.translateCaptions() {
    val captions = project.captionClips().filter { !project.locked[it.track] }
    if (captions.isEmpty()) {
        message("Translate", "There are no captions yet. Make them first (Auto Captions) or import subtitles.")
        return
    }
    list("Translate all captions to", TRANSLATE_TO) { pick ->
        val to = TRANSLATE_TO[pick]
        val app = applicationContext
        busy("Translate") { status ->
            status("Translating to $to…")
            val out = ServerCaptionProvider(app, ExportManager(app)).translate(captions.map { it.title.replace('\n', ' ') }, to)
            project.remember()
            project.setCaptionTexts(captions.indices.associate { captions[it].id to out[it] })
            captionPrefs().edit().putString("language", to).apply()
            changed()
            toast("Captions translated to $to")
        }
    }
}

// ---------- voices ----------

/** Speaks [text] into a new file. AI voices need login; when the server says no, the phone voice is used. */
private suspend fun StudioActivity.speak(text: String, locale: String, voiceIndex: Int, note: (String) -> Unit): File {
    val voice = TtsVoices[voiceIndex]
    val folder = studioFolder(this, "tts")
    val id = voice.elevenId
    var out = File(folder, "tts_${System.nanoTime()}." + (if (id != null) "mp3" else "wav"))
    var phone = id == null
    if (id != null) {
        when (val r = ElevenLabsApi.speak(id, text, locale, out)) {
            is ElevenLabsApi.Result.Ok -> if (r.remaining >= 0) note("AI voice: ${r.remaining} characters left today.")
            ElevenLabsApi.Result.Limit -> { note("Daily AI limit reached. The phone voice was used."); phone = true }
            ElevenLabsApi.Result.NoLogin -> { note("Log in to use AI voices. The phone voice was used."); phone = true }
            is ElevenLabsApi.Result.Fail -> { note(r.message + " The phone voice was used."); phone = true }
        }
        if (phone) {
            out.delete()
            out = File(folder, "tts_${System.nanoTime()}.wav")
        }
    }
    if (phone) {
        val error = TtsEngineUtil.synthesize(applicationContext, text, locale, voice, voiceIndex, out)
        if (error != null) {
            out.delete()
            throw IllegalStateException(error)
        }
    }
    if (!out.exists() || out.length() < 200L) throw IllegalStateException("The voice could not be created.")
    return out
}

/** A sound file of the app as a bin item and a clip at [at] on an audio track. */
internal suspend fun StudioActivity.placeSound(file: File, name: String, at: Float, wanted: Float? = null): Clip {
    val length = withContext(Dispatchers.IO) { MusicLibrary.durationOf(file) } / 1000f
    if (length <= 0f) throw IllegalStateException("The sound could not be read.")
    val asset = project.addAsset(name, AUDIO, Math.max(MIN_CLIP, length), 8)
    asset.uri = Uri.fromFile(file).toString()
    asset.hasAudio = true
    val app = applicationContext
    withContext(Dispatchers.IO) { AudioCache.prepare(app, asset) }
    return project.addSound(asset, at, wanted ?: asset.duration) ?: throw IllegalStateException("All audio tracks are locked.")
}

internal fun StudioActivity.showAdded(clip: Clip) {
    timeline.selectedId = clip.id
    showBin(AUDIO)
    project.asset(clip.assetId)?.let { select(it) }
    changed()
}

internal fun StudioActivity.textToSpeech() {
    val form = Form(this)
    var voice = 0
    var language = 0
    form.label("Text (max 1000 letters)")
    val input = EditText(this)
    input.textSize = 13f
    input.maxLines = 3
    input.filters = arrayOf(InputFilter.LengthFilter(1000))
    input.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
    form.box.addView(input)
    form.label("Voice (Dream, Adam, Liam = AI voices, need login)")
    form.grid(TtsVoices.map { it.name }.toTypedArray(), voice, 4) { voice = it }
    form.label("Language")
    form.choices(VOICE_LANGUAGES.map { it.first }.toTypedArray(), language) { language = it }
    val previewer = TtsPreviewer(this)
    form.button("▶  Listen") {
        val text = input.text.toString().trim().ifEmpty { "Hi, welcome to ClipVerse" }.take(200)
        val chosen = TtsVoices[voice]
        val locale = VOICE_LANGUAGES[language].second
        if (chosen.elevenId == null) previewer.toggle(voice, text, locale) { toast(it) }
        else {
            val index = voice
            jobs.launch {
                val file = File(cacheDir, "el_${chosen.elevenId}_${ElevenLabsApi.modelFor(locale)}.mp3")
                if (!file.exists() || file.length() < 500L) {
                    when (val r = ElevenLabsApi.sample(chosen.elevenId, locale, file)) {
                        is ElevenLabsApi.Result.Ok -> {}
                        ElevenLabsApi.Result.NoLogin -> { toast("Log in to hear the AI voices."); return@launch }
                        ElevenLabsApi.Result.Limit -> { toast("Daily limit reached."); return@launch }
                        is ElevenLabsApi.Result.Fail -> { toast(r.message); return@launch }
                    }
                }
                previewer.playFile(index, file) { toast(it) }
            }
        }
    }
    val scroll = ScrollView(this)
    scroll.addView(form.box)
    val dialog = AlertDialog.Builder(this).setTitle("Text to Speech").setView(scroll)
        .setPositiveButton("Add Voice", null).setNegativeButton("Cancel", null).create()
    dialog.setOnDismissListener { previewer.release() }
    dialog.show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val text = input.text.toString().trim()
        if (text.isEmpty()) {
            toast("Type some text first")
            return@setOnClickListener
        }
        dialog.dismiss()
        val locale = VOICE_LANGUAGES[language].second
        val index = voice
        val at = timeline.playhead
        busy("Text to Speech") { status ->
            status("Creating the voice…")
            var note = "Voice added to the timeline"
            val file = speak(text, locale, index) { note = it }
            val before = project.state()
            val clip = placeSound(file, "TTS: " + text.replace('\n', ' ').take(22), at)
            project.remember(before)
            showAdded(clip)
            toast(note)
        }
    }
}

internal fun StudioActivity.aiDub() {
    val captions = project.captionClips()
    if (captions.isEmpty()) {
        message("AI Dub", "There are no captions yet. Make them first (Auto Captions), and Translate them if you want another language.")
        return
    }
    list("AI Dub: choose the voice", TtsVoices.map { it.name + if (it.elevenId != null) "  (AI voice)" else "" }.toTypedArray()) { voice ->
        val language = captionPrefs().getString("language", "Urdu") ?: "Urdu"
        busy("AI Dub") { status ->
            val lines = dubLines(captions)
            val all = lines.joinToString(". ") { it.text }.replace(Regex("\\.\\s*\\."), ".")
            val locale = localeFor(all, language)
            // an AI voice reads everything at once (daily letters limit); the phone voice reads line by line, in step with the video
            val ai = TtsVoices[voice].elevenId != null
            if (ai && all.length > 1000) throw IllegalStateException("Too much text for an AI voice (max 1000 letters). Choose another voice.")
            val parts = if (ai) listOf(DubLine(lines.first().start, all)) else lines
            var note = "AI Dub added. The video's own sound is muted (Volume / Fade brings it back)."
            val made = ArrayList<Pair<DubLine, File>>()
            for ((n, line) in parts.withIndex()) {
                status("Creating the voice ${n + 1} of ${parts.size}…")
                made.add(line to speak(line.text, locale, voice) { note = "$it The video's own sound is muted." })
            }
            val before = project.state()
            var end = 0f
            var last: Clip? = null
            for ((line, file) in made) {
                val clip = placeSound(file, "Dub: " + line.text.take(22), Math.max(line.start, end))
                end = clip.end
                last = clip
            }
            for (clip in project.clips) {
                // picture clips, and video sound that was put on an audio track
                val video = isVideoTrack(clip.track) || project.asset(clip.assetId)?.type == VIDEO
                if (clip.assetId != -1 && video && !project.locked[clip.track]) clip.muted = true
            }
            project.remember(before)
            last?.let { showAdded(it) }
            toast(note)
        }
    }
}

// ---------- sound effects and music ----------

internal fun StudioActivity.soundEffects() {
    list("Sound Effects (added at the playhead)", SoundFx.names.toTypedArray()) { i ->
        val at = timeline.playhead
        busy("Sound Effects") {
            val file = withContext(Dispatchers.IO) {
                File(studioFolder(applicationContext, "sfx"), "sfx_$i.wav").also { SoundFx.write(i, it) }
            }
            val before = project.state()
            val clip = placeSound(file, SoundFx.names[i], at)
            project.remember(before)
            showAdded(clip)
        }
    }
}

internal fun StudioActivity.musicLibrary() {
    val at = timeline.playhead
    busy("Music Library") {
        val tracks = withContext(Dispatchers.IO) { MusicLibrary.list(applicationContext) }
        val names = arrayOf("＋ Import music from this phone", "\uD83C\uDFAC Music from a video (Gallery)") +
                tracks.map { it.name + "  (" + timecode(it.durationMs / 1000f).substring(3, 8) + ")" }.toTypedArray()
        list("Music Library", names) { i ->
            if (i == 0) openPicker()
            else if (i == 1) extractMusic()
            else busy("Music Library") {
                val track = tracks[i - 2]
                val copy = withContext(Dispatchers.IO) {
                    val target = File(studioFolder(applicationContext, "music"), track.file.name)
                    if (!target.exists() || target.length() != track.file.length()) track.file.copyTo(target, true)
                    target
                }
                val before = project.state()
                val clip = placeSound(copy, track.name, at)
                project.remember(before)
                showAdded(clip)
            }
        }
    }
}

// ---------- AI voice tools (ClipVerse AI server) ----------

internal fun StudioActivity.voiceTools() {
    val clip = project.clip(timeline.selectedId)
    val asset = clip?.let { project.asset(it.assetId) }
    val uri = asset?.uri
    if (clip == null || asset == null || uri == null || !asset.hasAudio || uri.startsWith("pcm:") || clip.frozen) {
        message("AI Voice Tools", "Select an imported video or music clip with sound on the timeline first.")
        return
    }
    list("AI Voice Tools (ClipVerse AI server)", arrayOf("Voice only (remove music)", "Remove vocals (keep music)")) { pick ->
        val op = if (pick == 0) "vocals" else "novocals"
        val app = applicationContext
        val speed = clip.speed
        val from = clip.offset
        val length = clip.duration * speed
        busy("AI Voice Tools") { status ->
            status("Preparing…")
            val folder = studioFolder(app, "ai")
            val source = Uri.parse(uri)
            var at = from.toDouble()
            var temporary = true
            val part = withContext(Dispatchers.IO) {
                val cut = File(folder, "part_${System.currentTimeMillis()}.mp4")
                val inside = SegmentCut.cut(app, source, (from * 1000).toLong(), ((from + length) * 1000).toLong(), cut)
                if (inside != null) {
                    at = inside / 1000.0
                    cut
                } else {
                    temporary = source.scheme != "file"
                    AiServer.toFile(app, source, folder)
                }
            }
            val out = File(folder, "${op}_${System.currentTimeMillis()}.m4a")
            try {
                AiServer.process(part, op, at, length.toDouble(), 1, out, status)
            } finally {
                if (temporary) part.delete()
            }
            val before = project.state()
            // the new sound takes the same place on the timeline, at the same speed
            val made = placeSound(out, (if (pick == 0) "Voice: " else "Music: ") + asset.name.take(20), clip.start, clip.duration)
            made.speed = speed
            project.clip(clip.id)?.muted = true
            project.remember(before)
            showAdded(made)
            toast("Done. The original sound of that clip is muted.")
        }
    }
}

// ---------- text styles ----------

internal fun StudioActivity.textStylePicker() {
    val clip = project.clip(timeline.selectedId)
    val title = clip != null && clip.assetId == -1
    val captions = project.captionClips()
    if (!title && captions.isEmpty()) {
        message("Text Styles", "Select a title or caption on the timeline first.")
        return
    }
    val names = arrayOf("Plain (no style)") + textLooks().map { it.name }.toTypedArray()
    list("Text Styles", names) { i ->
        val look = if (i == 0) "" else names[i]
        fun apply(targets: List<Clip>) {
            project.remember()
            for (target in targets) target.look = look
            changed()
        }
        val isCaption = title && captions.any { it.id == clip!!.id }
        if (!title) apply(captions)
        else if (!isCaption) apply(listOf(clip!!))
        else list("Use this style on", arrayOf("All captions", "Only this caption")) { which ->
            apply(if (which == 0) captions else listOf(clip!!))
        }
    }
}
