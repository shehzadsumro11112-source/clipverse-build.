package com.clipverse.app.feature.proeditor

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.clipverse.app.feature.editor.EditorFiles
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Holds the project (EditorState) and every edit operation. UI never edits lists directly. */
/** Most music tracks that can play together (Pro). */
const val MAX_TRACKS = 8

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private val _library = MutableStateFlow<List<LibraryTrack>>(emptyList())
    val library: StateFlow<List<LibraryTrack>> = _library.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val exporter = ExportManager(app)
    private val captions = ServerCaptionProvider(app, exporter)

    private val ids = AtomicLong(1)

    // ------------------------------------------------------------ draft

    /** The saved project this edit belongs to (Edit home > Projects). Set when the editor opens. */
    var projectId: String? = null

    /** Saves the edit as its project (every change, a moment later). */
    fun saveDraft(source: String) {
        val s = _state.value
        if (s.clips.isEmpty()) return
        val ctx = getApplication<Application>()
        val id = projectId ?: ProjectStore.newId().also { projectId = it }
        viewModelScope.launch(Dispatchers.IO) { ProjectStore.save(ctx, id, source, s) }
    }

    /** Saves the project right now (leaving the editor: the files must be marked as used before the editor folder is tidied). */
    fun saveDraftNow(source: String) {
        val s = _state.value
        if (s.clips.isEmpty()) return
        val id = projectId ?: ProjectStore.newId().also { projectId = it }
        ProjectStore.save(getApplication(), id, source, s)
    }

    /** Opens a saved project exactly as it was left. False when its videos are gone. */
    suspend fun openProject(id: String): Boolean {
        val ctx = getApplication<Application>()
        val saved = withContext(Dispatchers.IO) { ProjectStore.load(ctx, id) } ?: return false
        projectId = id
        ids.set(maxOf(ids.get(), ProDraft.maxId(saved) + 1))
        undoStack.clear(); redoStack.clear(); syncHistoryFlags()
        _state.value = saved.let { n -> val c = normalizeOverlaps(n.clips); if (c === n.clips) n else n.copy(clips = c) }
        return true
    }

    fun hasDraftFor(source: String): Boolean = ProDraft.exists(getApplication<Application>(), source)

    fun clearDraft() { ProDraft.clear(getApplication<Application>()) }

    /** Puts the saved edit back. Returns false when it could not be used (the files are gone). */
    suspend fun restoreDraft(source: String): Boolean {
        val ctx = getApplication<Application>()
        val saved = withContext(Dispatchers.IO) { ProDraft.load(ctx, source) } ?: return false
        var waited = 0
        while (_state.value.clips.isEmpty() && waited < 20) { kotlinx.coroutines.delay(100); waited++ }   // the video of this edit is still loading
        ids.set(maxOf(ids.get(), ProDraft.maxId(saved) + 1))
        undoStack.clear(); redoStack.clear(); syncHistoryFlags()
        _state.value = saved.let { n -> val c = normalizeOverlaps(n.clips); if (c === n.clips) n else n.copy(clips = c) }
        return true
    }

    // ------------------------------------------------------------ undo / redo

    private val undoStack = ArrayDeque<EditorState>()
    private val redoStack = ArrayDeque<EditorState>()
    private val _canUndo = MutableStateFlow(false)
    private val _canRedo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()
    private var lastKey: String? = null
    private var lastKeyTime = 0L

    private fun pushUndo() {
        val cur = _state.value
        if (cur.clips.isEmpty()) return                    // nothing to go back to yet
        undoStack.addLast(cur)
        if (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
        syncHistoryFlags()
    }

    private fun syncHistoryFlags() { _canUndo.value = undoStack.isNotEmpty(); _canRedo.value = redoStack.isNotEmpty() }

    /** Every edit goes through here, so it can be undone. [key] merges rapid changes (slider drags) into one step. */
    private fun mutate(key: String? = null, f: (EditorState) -> EditorState) {
        val now = android.os.SystemClock.uptimeMillis()
        if (key == null || key != lastKey || now - lastKeyTime > 1000) pushUndo()
        lastKey = key; lastKeyTime = now
        _state.update { st -> f(st).let { n -> val c = normalizeOverlaps(n.clips); if (c === n.clips) n else n.copy(clips = c) } }
    }

    /** One change of the movie tools (one step for Undo; steps with the same [key] that follow each other count as one). */
    fun change(key: String?, f: (EditorState) -> EditorState) = mutate(key, f)

    /** Rolling credits: black is put after the film, and the names go over it. */
    fun addCredits(text: String) {
        if (_state.value.clips.isEmpty()) { toast("Add a video first"); return }
        viewModelScope.launch {
            toast("Making the credits...")
            val ctx = getApplication<Application>()
            val black = withContext(Dispatchers.IO) {
                runCatching {
                    val b = android.graphics.Bitmap.createBitmap(1280, 720, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
                    File(ctx.cacheDir, "black.png").also { f -> f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; b.recycle() }
                }.getOrNull()
            }
            val clip = black?.let { ImageToVideo.make(ctx, Uri.fromFile(it)) }?.let { withContext(Dispatchers.IO) { readClip(it) } }
            if (clip == null) { toast("The credits could not be made"); return@launch }
            mutate { s ->
                val roll = Movie.credits(text, s.totalMs, outputAspect(s)) { ids.getAndIncrement() }
                if (roll.items.isEmpty()) return@mutate s
                var rest = roll.lengthMs + 300L
                val more = ArrayList<Clip>()
                while (rest > 0L) { val len = minOf(rest, clip.sourceDurationMs); more += clip.copy(id = ids.getAndIncrement(), startMs = 0L, endMs = maxOf(len, 300L)); rest -= len }
                s.copy(clips = s.clips + more, texts = s.texts + roll.items, selectedClipId = null, selectedTextId = null, selectedOverlayId = null, selectedImageId = null, selectedAudio = false)
            }
            toast("Credits added at the end")
        }
    }

    // ------------------------------------------------------------ my effects (brought in from outside)

    private val _myFx = MutableStateFlow<List<MyFx.Item>>(emptyList())
    val myFx = _myFx.asStateFlow()
    private val _fxBusy = MutableStateFlow<Int?>(null)
    val fxBusy = _fxBusy.asStateFlow()                    // null = nothing is read now, else how many are in already

    fun refreshMyFx() { viewModelScope.launch { _myFx.value = withContext(Dispatchers.IO) { MyFx.list(getApplication<Application>()) } } }

    fun importMyFx(uris: List<Uri>) {
        if (uris.isEmpty() || _fxBusy.value != null) return
        _fxBusy.value = 0
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val d = try { withContext(Dispatchers.IO) { MyFx.import(ctx, uris) { _fxBusy.value = it } } } finally { _fxBusy.value = null }
            _myFx.value = withContext(Dispatchers.IO) { MyFx.list(ctx) }
            toast(when {
                d.noRoom -> "Your phone is full. ${d.added} added."
                d.added == 0 -> "This file cannot be used. Use a video, PNG, GIF, sound, .cube or .zip."
                d.refused.isNotEmpty() -> "${d.added} added, ${d.refused.size} could not be used"
                else -> if (d.added == 1) "Effect added" else "${d.added} effects added"
            })
        }
    }

    fun deleteMyFx(i: MyFx.Item) {
        viewModelScope.launch {
            val ctx = getApplication<Application>(); val path = i.file.path; val s = _state.value
            val used = s.lutPath == path || s.overlays.any { it.uri.path == path } || s.audio?.uri?.path == path || s.extraAudios.any { it.uri.path == path } ||
                withContext(Dispatchers.IO) { path in ProjectStore.usedPaths(ctx) }
            if (used) { toast("This effect is used in one of your projects"); return@launch }
            withContext(Dispatchers.IO) { i.file.delete() }
            refreshMyFx()
        }
    }

    fun useMyFx(i: MyFx.Item, atMs: Long) {
        val s0 = _state.value
        if (s0.clips.isEmpty()) { toast("Add a video first"); return }
        val uri = Uri.fromFile(i.file)
        when (i.kind) {
            MyFx.Kind.LUT -> { mutate { it.copy(lutPath = i.file.path, lutName = i.name) }; toast("Colour look is on") }
            MyFx.Kind.PICTURE -> addImage(uri, atMs, cover = true)
            MyFx.Kind.GIF -> addGif(uri, atMs)
            MyFx.Kind.SOUND -> {
                if (s0.audio != null && (!com.clipverse.app.core.pro.ProAccess.isPaidPro || s0.extraAudios.size + 1 >= MAX_TRACKS)) { toast("No free audio track. Remove one first."); return }
                viewModelScope.launch {
                    val len = withContext(Dispatchers.IO) { MusicLibrary.durationOf(i.file) }
                    if (len <= 0L) { toast("The sound could not be loaded"); return@launch }
                    mutate { s ->
                        val item = AudioItem(ids.getAndIncrement(), uri, i.name, durationMs = len, startMs = atMs.coerceIn(0L, maxOf(0L, s.totalMs - 300L)))
                        if (s.audio == null) s.copy(audio = item) else s.copy(extraAudios = s.extraAudios + item)
                    }
                    toast("Sound added")
                }
            }
            else -> addOverlay(uri, atMs, fx = i.kind)
        }
    }

    /** Call once when a drag starts, so the whole drag is one undo step. */
    fun beginGesture() { lastKey = null; pushUndo() }

    private fun restore(target: EditorState) {
        _state.value = target.copy(
            selectedClipId = target.selectedClipId?.takeIf { id -> target.clips.any { it.id == id } },
            selectedTextId = target.selectedTextId?.takeIf { id -> target.texts.any { it.id == id } },
            selectedOverlayId = target.selectedOverlayId?.takeIf { id -> target.overlays.any { it.id == id } },
            selectedImageId = target.selectedImageId?.takeIf { id -> target.images.any { it.id == id } }
        )
        lastKey = null
        syncHistoryFlags()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_state.value)
        restore(prev)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_state.value)
        restore(next)
    }

    /** Path of the video the editor was started with (so edits survive leaving and coming back). */
    var loadedFor: String? = null
    var musicFor: String? = null

    fun toast(msg: String) { _messages.tryEmit(msg) }

    fun reset() { _state.value = EditorState(); undoStack.clear(); redoStack.clear(); syncHistoryFlags() }

    fun clearAll() { loadedFor = null; reset() }

    // ------------------------------------------------------------ clips

    fun addVideos(uris: List<Uri>) {
        viewModelScope.launch {
            val clips = withContext(Dispatchers.IO) { uris.mapNotNull { readClip(it) } }
            if (clips.isEmpty()) { toast("The video could not be loaded"); return@launch }
            mutate { it.copy(clips = it.clips + clips) }
        }
    }

    private fun readClip(uri: Uri): Clip? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(getApplication<Application>(), uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: return null
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 1080
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 1920
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            Clip(ids.getAndIncrement(), uri, dur, 0, dur, w, h)
        } finally {
            r.release()
        }
    }.getOrNull()

    fun selectClip(id: Long?) = _state.update { it.copy(selectedAudio = false, selectedClipId = id, selectedTextId = null, selectedOverlayId = null, selectedImageId = null) }

    /** The selected clip, or the clip under the playhead if nothing is selected. */
    fun targetClip(positionMs: Long): Clip? {
        val s = _state.value
        s.selectedClipId?.let { id -> s.clips.firstOrNull { it.id == id }?.let { return it } }
        var acc = 0L
        for (c in s.clips) {
            if (positionMs < acc + c.timelineMs) return c
            acc += c.timelineMs
        }
        return s.clips.lastOrNull()
    }

    fun split(positionMs: Long) {
        com.clipverse.app.core.util.CrashReport.crumb("split")
        val s = _state.value
        var acc = 0L
        var idx = -1
        for ((i, c) in s.clips.withIndex()) {
            if (positionMs < acc + c.timelineMs) { idx = i; break }
            acc += c.timelineMs
        }
        if (idx < 0) return
        val c = s.clips[idx]
        val inClip = ((positionMs - acc) * c.speed).toLong()
        if (inClip < 300 || (c.endMs - c.startMs) - inClip < 300) {
            toast("Move the playhead inside the clip"); return
        }
        val cut = c.startMs + inClip
        val first = c.copy(endMs = cut, transition = 0, animOut = null)      // the new cut starts without a transition; the old one stays at the end of the second half
        val second = c.copy(id = ids.getAndIncrement(), startMs = cut, ovSrcMs = 0L, animIn = null)   // In animation stays on the first half, Out on the second
        mutate {
            it.copy(clips = it.clips.toMutableList().apply { set(idx, first); add(idx + 1, second) }, selectedClipId = second.id)
        }
    }

    private var freezeBusy = false

    /**
     * Freeze frame: splits the clip at the playhead and puts a silent "still" clip of [seconds] between the halves.
     * The still is made off the main thread. Texts / pictures / overlays / music that start after the playhead move
     * later by the same time; a text or picture that is showing at the playhead is made longer. One undo step.
     */
    fun freeze(positionMs: Long, seconds: Float) {
        if (freezeBusy) return
        val s = _state.value
        var acc = 0L
        var idx = -1
        for ((i, c) in s.clips.withIndex()) {
            if (positionMs < acc + c.timelineMs) { idx = i; break }
            acc += c.timelineMs
        }
        if (idx < 0) { toast("Move the playhead inside the clip"); return }
        val c = s.clips[idx]
        val inClip = ((positionMs - acc) * c.speed).toLong()
        if (inClip < 300 || (c.endMs - c.startMs) - inClip < 300) { toast("Move the playhead inside the clip"); return }
        val cut = c.startMs + inClip
        val durMs = (seconds * 1000f).toLong().coerceIn(1000L, 5000L)
        freezeBusy = true
        toast("Creating freeze frame...")
        viewModelScope.launch {
            try {
                val dir = File(getApplication<Application>().cacheDir, "freeze").apply { mkdirs() }
                val out = File(dir, "freeze_${System.currentTimeMillis()}.mp4")
                val size = exporter.freezeFrame(c.uri, cut, durMs / 1000f, out)
                if (size == null) { toast("The freeze frame could not be created."); return@launch }
                applyFreeze(c.id, cut, out, durMs, size.first, size.second)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("The freeze frame could not be created.")
            } finally {
                freezeBusy = false
            }
        }
    }

    private var reverseBusy = false

    /** Replaces the clip with a reversed (silent) copy made on the phone. One undo step. */
    fun reverseClip(clipId: Long) {
        if (reverseBusy) { toast("Reverse is still working"); return }
        val c = _state.value.clips.firstOrNull { it.id == clipId } ?: return
        val len = c.endMs - c.startMs
        if (len > 30_000) { toast("Reverse works on clips up to 30 seconds. Split or trim first."); return }
        reverseBusy = true
        toast("Reversing...")
        viewModelScope.launch {
            try {
                // filesDir (not cache) so a saved draft keeps working
                val dir = File(getApplication<Application>().filesDir, "reverse").apply { mkdirs() }
                val out = File(dir, "reverse_${System.currentTimeMillis()}.mp4")
                val hasSound = ReverseVideo.make(getApplication(), c.uri, c.startMs, c.endMs, out)
                val now = _state.value.clips.firstOrNull { it.id == clipId }
                if (now == null || now.startMs != c.startMs || now.endMs != c.endMs) {
                    out.delete(); toast("The clip changed. Please try again."); return@launch
                }
                mutate { s ->
                    s.copy(clips = s.clips.map {
                        if (it.id != clipId) it
                        else it.copy(uri = out.toUri(), sourceDurationMs = len, startMs = 0L, endMs = len, volume = if (hasSound) it.volume else 0f, ovSrcMs = 0L)
                    })
                }
                toast(if (hasSound) "Clip reversed" else "Clip reversed (without sound)")
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("Reverse failed: ${e.message}")
            } finally {
                reverseBusy = false
            }
        }
    }

    // ------------------------------------------------------------ AI tools on our Oracle server (AiServerTools.kt)
    /** What the AI server is doing now ("Uploading 40%", "Working 12%" ...), null = nothing. The editor shows it with a Cancel. */
    private val _aiTask = MutableStateFlow<String?>(null)
    val aiTask: StateFlow<String?> = _aiTask.asStateFlow()
    private var aiJob: kotlinx.coroutines.Job? = null

    fun cancelAiTask() { aiJob?.cancel(); aiJob = null; _aiTask.value = null }

    private fun aiRun(title: String, block: suspend (status: (String) -> Unit) -> Unit) {
        if (aiJob?.isActive == true) { toast("Another AI tool is still working"); return }
        _aiTask.value = "$title: starting..."
        aiJob = viewModelScope.launch {
            try {
                block { st -> _aiTask.value = "$title: $st" }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("$title failed: ${e.message ?: "unknown error"}")
            } finally {
                _aiTask.value = null
            }
        }
    }

    /** The part of clip [c] that is used, as a small file to upload: (file, where the clip starts in it in seconds). */
    private suspend fun clipPart(c: Clip, dir: File): Pair<File, Double> = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val cut = File(dir, "part_${System.currentTimeMillis()}.mp4")
        val at = SegmentCut.cut(app, c.uri, c.startMs, c.endMs, cut)
        if (at != null) cut to at / 1000.0 else AiServer.toFile(app, c.uri, dir) to c.startMs / 1000.0
    }

    /** Stabilize (server, ffmpeg vidstab) or smooth slow-mo [factor] 2 / 4 (server, motion interpolation) for clip [clipId]. */
    fun serverClipTool(clipId: Long, op: String, factor: Int = 2) {
        val c = _state.value.clips.firstOrNull { it.id == clipId } ?: run { toast("Select a clip first"); return }
        val len = c.endMs - c.startMs
        val max = if (op == "slowmo") 10_000L else 60_000L
        if (len > max + 400L) { toast("This works on clips up to ${max / 1000} seconds. Split or trim first."); return }
        val title = if (op == "slowmo") "Smooth slow-mo" else "Stabilize"
        aiRun(title) { status ->
            val app = getApplication<Application>()
            val tmp = File(app.cacheDir, "ai").apply { mkdirs() }
            val (part, at) = clipPart(c, tmp)
            val out = File(File(app.filesDir, "ai").apply { mkdirs() }, "${op}_${System.currentTimeMillis()}.mp4")
            try {
                AiServer.process(part, op, at, len / 1000.0, factor, out, status)
            } finally { if (part.parentFile == tmp) part.delete() }
            val (w, h, d) = withContext(Dispatchers.IO) { AiServer.videoInfo(out) }
            if (d <= 0L) { out.delete(); throw IllegalStateException("The result could not be read") }
            val now = _state.value.clips.firstOrNull { it.id == clipId }
            if (now == null || now.startMs != c.startMs || now.endMs != c.endMs) { out.delete(); toast("The clip changed. Please try again."); return@aiRun }
            mutate { s ->
                s.copy(clips = s.clips.map {
                    if (it.id != clipId) it
                    else it.copy(uri = out.toUri(), sourceDurationMs = d, startMs = 0L, endMs = d, ovSrcMs = 0L,
                        width = if (w > 0) w else it.width, height = if (h > 0) h else it.height,
                        speed = if (op == "slowmo") 1f else it.speed)
                })
            }
            toast(if (op == "slowmo") "Smooth slow-mo done (${factor}x slower)" else "Clip stabilized")
        }
    }

    /** Voice only (server, demucs): the clip's voice without music / noise becomes its own audio track; the clip is muted. */
    fun isolateClipVoice(clipId: Long) {
        val s0 = _state.value
        val c = s0.clips.firstOrNull { it.id == clipId } ?: run { toast("Select a clip first"); return }
        if (c.speed != 1f) { toast("Set the clip speed to 1x first"); return }
        if (s0.audio != null && (!com.clipverse.app.core.pro.ProAccess.isPaidPro || s0.extraAudios.size + 1 >= MAX_TRACKS)) {
            toast("No free audio track. Remove one first."); return
        }
        val len = c.endMs - c.startMs
        if (len > 360_000L) { toast("Voice only works on clips up to 6 minutes"); return }
        aiRun("Voice only") { status ->
            val app = getApplication<Application>()
            val tmp = File(app.cacheDir, "ai").apply { mkdirs() }
            val (part, at) = clipPart(c, tmp)
            val out = File(File(app.filesDir, "ai").apply { mkdirs() }, "voice_${System.currentTimeMillis()}.m4a")
            try { AiServer.process(part, "vocals", at, len / 1000.0, 1, out, status) } finally { if (part.parentFile == tmp) part.delete() }
            val dur = withContext(Dispatchers.IO) { MusicLibrary.durationOf(out) }
            mutate { s ->
                var offset = 0L
                for (x in s.clips) { if (x.id == clipId) break; offset += x.timelineMs }
                val item = AudioItem(ids.getAndIncrement(), out.toUri(), "Voice only", dur, startMs = offset, waveform = true)
                val clips = s.clips.map { if (it.id == clipId) it.copy(volume = 0f) else it }
                if (s.audio == null) s.copy(audio = item, clips = clips) else s.copy(extraAudios = s.extraAudios + item, clips = clips)
            }
            toast("Voice only added as a track. The clip's own sound is muted.")
        }
    }

    /** Selected music / sound track: [keepVocals] = vocals only, else remove the vocals (karaoke). Server, demucs. */
    fun trackVocals(keepVocals: Boolean) {
        val a = _state.value.selectedTrack ?: run { toast("Select a music track first"); return }
        val len = minOf(a.durationMs, a.barLengthMs(_state.value.totalMs))
        if (len > 360_000L) { toast("This works on sounds up to 6 minutes. Cut it first."); return }
        val title = if (keepVocals) "Vocals only" else "Remove vocals"
        aiRun(title) { status ->
            val app = getApplication<Application>()
            val tmp = File(app.cacheDir, "ai").apply { mkdirs() }
            val src = withContext(Dispatchers.IO) { AiServer.toFile(app, a.uri, tmp) }
            val out = File(File(app.filesDir, "ai").apply { mkdirs() }, "${if (keepVocals) "vocals" else "novocals"}_${System.currentTimeMillis()}.m4a")
            try { AiServer.process(src, if (keepVocals) "vocals" else "novocals", a.inMs / 1000.0, len / 1000.0, 1, out, status) }
            finally { if (src.parentFile == tmp) src.delete() }
            val dur = withContext(Dispatchers.IO) { MusicLibrary.durationOf(out) }
            mutate { s ->
                fun fix(t: AudioItem) = if (t.id != a.id) t else t.copy(uri = out.toUri(), inMs = 0L, durationMs = dur, name = t.name.substringBefore(" (") + if (keepVocals) " (vocals)" else " (no vocals)")
                s.copy(audio = s.audio?.let { fix(it) }, extraAudios = s.extraAudios.map { fix(it) }, voice = s.voice?.let { fix(it) })
            }
            toast(if (keepVocals) "Only the vocals are left" else "Vocals removed")
        }
    }

    // ------------------------------------------------------------ Background Remove (ML Kit, on the phone)
    private var bgBusy = false

    /** Replaces clip [clipId] by a new clip where everything except the person is [mode] (see BackgroundRemover.modeNames). */
    fun removeBackground(clipId: Long, mode: Int) {
        if (bgBusy) { toast("Background Remove is still working"); return }
        val c = _state.value.clips.firstOrNull { it.id == clipId } ?: run { toast("Select a clip first"); return }
        val len = c.endMs - c.startMs
        if (len > BackgroundRemover.MAX_SEC * 1000L) { toast("Background Remove works on clips up to ${BackgroundRemover.MAX_SEC} seconds. Split or trim first."); return }
        bgBusy = true
        toast("Removing the background... this takes a while, please keep the app open")
        viewModelScope.launch {
            var out: File? = null
            try {
                val dir = File(getApplication<Application>().filesDir, "bgremove").apply { mkdirs() }
                val file = File(dir, "bg_${System.currentTimeMillis()}.mp4")
                out = file
                var lastShown = 0
                val hasSound = BackgroundRemover.make(getApplication(), c.uri, c.startMs, c.endMs, mode, file) { p ->
                    if (p >= lastShown + 25) { lastShown = p - p % 25; toast("Background Remove $lastShown%") }
                }
                val now = _state.value.clips.firstOrNull { it.id == clipId }
                if (now == null || now.startMs != c.startMs || now.endMs != c.endMs) {
                    file.delete(); toast("The clip changed. Please try again."); return@launch
                }
                mutate { s ->
                    s.copy(clips = s.clips.map {
                        if (it.id != clipId) it
                        else it.copy(uri = file.toUri(), sourceDurationMs = len, startMs = 0L, endMs = len, volume = if (hasSound) it.volume else 0f, ovSrcMs = 0L)
                    })
                }
                toast("Background removed")
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                out?.delete()
                throw e
            } catch (e: Throwable) {
                out?.delete()
                toast("Background Remove failed: ${e.message ?: "unknown error"}")
            } finally {
                bgBusy = false
            }
        }
    }

    // ------------------------------------------------------------ AutoCut: cuts the silent gaps out of the clips
    private var autoCutBusy = false

    fun autoCut() {
        if (autoCutBusy) { toast("AutoCut is still working"); return }
        val clips = _state.value.clips
        if (clips.isEmpty()) return
        autoCutBusy = true
        toast("AutoCut: listening for silent parts...")
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val plans: Map<Long, Triple<Long, Long, List<Pair<Long, Long>>>> = withContext(Dispatchers.IO) {
                    val m = HashMap<Long, Triple<Long, Long, List<Pair<Long, Long>>>>()
                    for (c in clips) {
                        if (c.volume == 0f) continue
                        val parts = runCatching { AutoCut.keepParts(app, c.uri, c.startMs, c.endMs) }.getOrNull() ?: continue
                        m[c.id] = Triple(c.startMs, c.endMs, parts)
                    }
                    m
                }
                if (plans.isEmpty()) { toast("No silent parts found to cut"); return@launch }
                var removedMs = 0L
                for ((_, p) in plans) removedMs += (p.second - p.first) - p.third.sumOf { it.second - it.first }
                mutate { s ->
                    s.copy(clips = s.clips.flatMap { c ->
                        val p = plans[c.id]
                        if (p == null || p.first != c.startMs || p.second != c.endMs) listOf(c)
                        else p.third.mapIndexed { i, (a, b) ->
                            c.copy(
                                id = if (i == 0) c.id else ids.getAndIncrement(),
                                startMs = a, endMs = b,
                                transition = if (i == p.third.lastIndex) c.transition else 0,
                                ovSrcMs = if (i == 0 && a == c.startMs) c.ovSrcMs else 0L
                            )
                        }
                    })
                }
                toast("AutoCut: ${removedMs / 100 / 10.0} s of silence removed")
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("AutoCut failed: ${e.message ?: "unknown error"}")
            } finally {
                autoCutBusy = false
            }
        }
    }

    private fun applyFreeze(clipId: Long, cut: Long, file: File, durMs: Long, w: Int, h: Int) {
        val now = _state.value
        val idx = now.clips.indexOfFirst { it.id == clipId }
        val c = now.clips.getOrNull(idx)
        if (c == null || cut < c.startMs + 300 || cut > c.endMs - 300) { toast("The clip changed. Please try again."); return }
        val before = now.clips.take(idx).sumOf { it.timelineMs }
        val p = before + ((cut - c.startMs) / c.speed).toLong()       // timeline time of the freeze
        val first = c.copy(endMs = cut, transition = 0)
        val still = Clip(ids.getAndIncrement(), file.toUri(), durMs, 0L, durMs, w, h, speed = 1f, volume = 0f)
        val second = c.copy(id = ids.getAndIncrement(), startMs = cut, ovSrcMs = 0L)
        mutate { s ->
            val i = s.clips.indexOfFirst { it.id == clipId }
            if (i < 0) return@mutate s
            s.copy(
                clips = s.clips.toMutableList().apply { set(i, first); add(i + 1, still); add(i + 2, second) },
                texts = s.texts.map { t ->
                    if (t.startMs >= p) t.copy(startMs = t.startMs + durMs, endMs = t.endMs + durMs)
                    else if (t.endMs > p) t.copy(endMs = t.endMs + durMs) else t
                },
                images = s.images.map { l ->
                    if (l.startMs >= p) l.copy(startMs = l.startMs + durMs, endMs = l.endMs + durMs)
                    else if (l.endMs > p) l.copy(endMs = l.endMs + durMs) else l
                },
                overlays = s.overlays.map { o -> if (o.timelineStartMs >= p) o.copy(timelineStartMs = o.timelineStartMs + durMs) else o },
                audio = s.audio?.let { a -> if (a.startMs >= p) a.copy(startMs = a.startMs + durMs) else a },
                extraAudios = s.extraAudios.map { a -> if (a.startMs >= p) a.copy(startMs = a.startMs + durMs) else a },
                voice = s.voice?.let { a -> if (a.startMs >= p) a.copy(startMs = a.startMs + durMs) else a },
                coverMs = if (s.coverMs >= p) s.coverMs + durMs else s.coverMs,
                selectedClipId = still.id
            )
        }
        toast("Freeze frame added")
    }

    fun deleteClip(id: Long) = mutate { s ->
        s.copy(clips = s.clips.filterNot { it.id == id }, selectedClipId = null)
    }

    fun duplicateClip(id: Long) = mutate { s ->
        val i = s.clips.indexOfFirst { it.id == id }
        if (i < 0) s else {
            val copy = s.clips[i].copy(id = ids.getAndIncrement())
            s.copy(clips = s.clips.toMutableList().apply { add(i + 1, copy) }, selectedClipId = copy.id)
        }
    }

    /** The clip goes to another place on the main track (held and pulled there in the upright editor). A transition stays with the clip before its cut. */
    fun moveClip(id: Long, to: Int) {
        val from = _state.value.clips.indexOfFirst { it.id == id }
        if (from < 0 || to == from || to !in _state.value.clips.indices) return
        com.clipverse.app.core.util.CrashReport.crumb("moveClip $from -> $to")
        mutate { s ->
            s.copy(
                clips = s.clips.toMutableList().apply { add(to, removeAt(from)) }, selectedClipId = id,
                selectedAudio = false, selectedTextId = null, selectedOverlayId = null, selectedImageId = null
            )
        }
    }

    /** The own sound of every main clip off / on. */
    fun muteAll(off: Boolean) = mutate { s -> s.copy(clips = s.clips.map { it.copy(volume = if (off) 0f else 1f) }) }

    /** Another video / photo in the place of this clip. It keeps its place, its length (as far as the new video is long enough) and its looks. */
    fun replaceClip(id: Long, uri: Uri) {
        viewModelScope.launch {
            val n = loadMedia(listOf(uri)).firstOrNull()
            if (n == null) { toast("The video could not be loaded"); return@launch }
            updateClip(id) { c ->
                val len = minOf(n.sourceDurationMs, c.endMs - c.startMs)
                c.copy(uri = n.uri, sourceDurationMs = n.sourceDurationMs, startMs = 0L, endMs = len, ovSrcMs = 0L, width = n.width, height = n.height)
            }
        }
    }

    /** A main clip becomes a layer on top of the video, at the time where it was. */
    fun clipToLayer(id: Long) {
        val now = _state.value
        val at = now.clips.indexOfFirst { it.id == id }
        if (at < 0) return
        if (now.clips.size < 2) { toast("Add another clip first. The main track needs one."); return }
        if (now.overlays.size >= TimelineLayout.MaxOverlays) { toast("Up to ${TimelineLayout.MaxOverlays} video layers"); return }
        mutate { s ->
            val c = s.clips[at]
            val rest = s.clips.filterNot { it.id == id }
            val total = rest.sumOf { it.timelineMs }
            val start = s.clips.take(at).sumOf { it.timelineMs }.coerceIn(0L, maxOf(0L, total - 300L))
            val len = (minOf(c.timelineMs, maxOf(300L, total - start)) * c.speed).toLong()
            val o = OverlayClip(
                ids.getAndIncrement(), c.uri, c.sourceDurationMs, c.startMs, minOf(c.endMs, c.startMs + len), c.width, c.height,
                timelineStartMs = start, volume = c.volume, speed = c.speed
            )
            s.copy(clips = rest, overlays = s.overlays + o, selectedOverlayId = o.id, selectedClipId = null, selectedImageId = null, selectedTextId = null, selectedAudio = false)
        }
    }

    /** A layer becomes a clip of the main track, at the cut nearest to where it was. */
    fun layerToMain(id: Long) {
        val o = _state.value.overlays.firstOrNull { it.id == id } ?: return
        mutate { s ->
            var acc = 0L
            var idx = s.clips.size
            for ((i, c) in s.clips.withIndex()) {
                if (o.timelineStartMs < acc + c.timelineMs / 2) { idx = i; break }
                acc += c.timelineMs
            }
            val c = Clip(ids.getAndIncrement(), o.uri, o.sourceDurationMs, o.startMs, o.endMs, o.width, o.height, speed = o.speed, volume = o.volume)
            s.copy(clips = s.clips.toMutableList().apply { add(idx, c) }, overlays = s.overlays.filterNot { it.id == id }, selectedClipId = c.id, selectedOverlayId = null, selectedImageId = null, selectedTextId = null, selectedAudio = false)
        }
    }

    private fun updateClip(id: Long, key: String? = null, f: (Clip) -> Clip) = mutate(key) { s ->
        s.copy(clips = s.clips.map { if (it.id == id) f(it) else it })
    }

    fun setTrim(id: Long, startMs: Long, endMs: Long) = updateClip(id) { it.copy(startMs = startMs, endMs = endMs) }
    fun setSpeed(id: Long, speed: Float) = updateClip(id, "speed") { it.copy(speed = speed) }
    fun setVolume(id: Long, volume: Float) = updateClip(id, "volume") { it.copy(volume = volume) }
    fun setClipVoiceFx(id: Long, fx: Int) = updateClip(id) { it.copy(voiceFx = fx) }
    fun setVoiceOverFx(fx: Int) = mutate { it.copy(voice = it.voice?.copy(voiceFx = fx)) }
    fun toggleDenoise(id: Long) = updateClip(id) { it.copy(denoise = !it.denoise) }
    fun setMotion(id: Long, motion: Int) = updateClip(id) { it.copy(motion = motion, keyframes = motionKeyframes(motion, it.timelineMs)) }

    /** Speed curve: the clip is cut into parts, each part gets its own speed. [curve] null = back to normal speed. */
    fun applySpeedCurve(id: Long, curve: SpeedCurve?) {
        val s0 = _state.value
        val idx = s0.clips.indexOfFirst { it.id == id }
        if (idx < 0) return
        val c = s0.clips[idx]
        if (curve == null) { updateClip(id) { it.copy(speed = 1f) }; return }
        val len = c.endMs - c.startMs
        if (curve.parts.any { (share, _) -> (len * share).toLong() < 300L }) { toast("This clip is too short for this curve"); return }
        var at = c.startMs
        val pieces = curve.parts.mapIndexed { i, (share, speed) ->
            val end = if (i == curve.parts.lastIndex) c.endMs else at + (len * share).toLong()
            val piece = c.copy(id = if (i == 0) c.id else ids.getAndIncrement(), startMs = at, endMs = end, speed = speed)
            at = end
            piece
        }
        mutate { s -> s.copy(clips = s.clips.toMutableList().apply { removeAt(idx); addAll(idx, pieces) }, selectedClipId = c.id) }
        toast("Speed curve applied")
    }

    /** Beat sync: finds the beat of the music and cuts the video on every [every]-th beat. */
    fun beatSync(every: Int) {
        val s0 = _state.value
        val a = s0.selectedTrack ?: s0.audio
        if (a == null) { toast("Add a music track first"); return }
        if (s0.clips.isEmpty()) return
        viewModelScope.launch {
            toast("Finding the beat...")
            val beats = withContext(Dispatchers.IO) { BeatDetector.detect(getApplication<Application>(), a.uri, a.inMs) }
            if (beats.size < 3) { toast("Could not find a clear beat in this music"); return@launch }
            val total = _state.value.totalMs
            val times = ArrayList<Long>()
            beats.filterIndexed { i, _ -> i % every.coerceAtLeast(1) == 0 }.forEach { b ->
                if (b < a.inMs || b >= a.inMs + a.durationMs) return@forEach
                val t = a.startMs + (b - a.inMs)
                if (t in 600L..(total - 600L) && (times.isEmpty() || t - times.last() >= 600L)) times += t
            }
            if (times.isEmpty()) { toast("No beat inside the video"); return@launch }
            mutate { s -> s.copy(clips = splitClipsAt(s.clips, times)) }
            toast("Cut on ${times.size} beats")
        }
    }

    private fun splitClipsAt(clips: List<Clip>, times: List<Long>): List<Clip> {
        var list = clips
        for (t in times) {
            var acc = 0L
            val out = ArrayList<Clip>()
            var done = false
            for (c in list) {
                if (!done && t > acc && t < acc + c.timelineMs) {
                    val inClip = ((t - acc) * c.speed).toLong()
                    if (inClip >= 300 && (c.endMs - c.startMs) - inClip >= 300) {
                        val cut = c.startMs + inClip
                        out += c.copy(endMs = cut, transition = 0); out += c.copy(id = ids.getAndIncrement(), startMs = cut, ovSrcMs = 0L); done = true
                        acc += c.timelineMs; continue
                    }
                }
                out += c; acc += c.timelineMs
            }
            list = out
        }
        return list
    }

    fun toggleMute(id: Long) = updateClip(id) { it.copy(volume = if (it.volume == 0f) 1f else 0f) }

    // ------------------------------------------------------------ text / captions / stickers

    fun addText(text: String, kind: TextKind, positionMs: Long): Long {
        val s = _state.value
        val start = positionMs
        val end = (start + if (kind == TextKind.CAPTION) 2000 else 3000)
            .coerceAtMost(maxOf(s.totalMs, start + 500)).coerceAtLeast(start + 500)
        val item = TextItem(
            id = ids.getAndIncrement(), text = text, kind = kind, startMs = start, endMs = end,
            sizeFrac = when (kind) { TextKind.STICKER -> 0.16f; TextKind.CAPTION -> 0.05f; TextKind.TEXT -> 0.07f },
            y = if (kind == TextKind.CAPTION) 0.82f else 0.5f
        )
        mutate { it.copy(texts = it.texts + item, selectedTextId = item.id, selectedClipId = null, selectedOverlayId = null, selectedImageId = null) }
        return item.id
    }

    /** Adds an animated text template at the play head (ready style, font and animation). */
    fun addTextPreset(p: TextPreset, positionMs: Long) {
        val id = addText(p.text, TextKind.TEXT, positionMs)
        mutate { s ->
            s.copy(texts = s.texts.map {
                if (it.id != id) it
                else it.copy(styleIndex = p.style.coerceIn(0, textStyles.lastIndex), fontIndex = p.font.coerceIn(0, fontSpecs.lastIndex),
                    animIn = p.animIn, animOut = p.animOut, animLoop = p.animLoop, sizeFrac = p.size, curve = p.curve, y = 0.3f)
            }, selectedTextId = id)
        }
    }

    private fun updateSelectedText(f: (TextItem) -> TextItem): Boolean {
        val id = _state.value.selectedTextId ?: return false
        mutate { s -> s.copy(texts = s.texts.map { if (it.id == id) f(it) else it }) }
        return true
    }

    fun updateText(id: Long, text: String) = mutate { s ->
        s.copy(texts = s.texts.map { if (it.id == id) it.copy(text = text, hiStart = if (it.hiEnd in 1..text.length) it.hiStart else -1, hiEnd = if (it.hiEnd in 1..text.length) it.hiEnd else -1) else it })
    }

    /** Finger drag / pinch / twist on the preview (call beginGesture() first). */
    fun transformText(id: Long, dx: Float, dy: Float, zoom: Float, turn: Float) = _state.update { s ->
        s.copy(texts = s.texts.map {
            if (it.id != id) it else {
                var r = (it.rotation + turn) % 360f
                if (r < 0f) r += 360f
                it.copy(
                    x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f),
                    sizeFrac = (it.sizeFrac * zoom).coerceIn(0.02f, 0.4f), rotation = r
                )
            }
        })
    }

    fun duplicateText(id: Long) {
        val s0 = _state.value
        val t0 = s0.texts.firstOrNull { it.id == id } ?: return
        if (t0.kind == TextKind.CAPTION && t0.groupId != 0L) {
            // a word-by-word caption: the whole group is copied and placed right after the original
            val grp = s0.texts.filter { it.groupId == t0.groupId }
            val from = grp.minOf { it.startMs }; val to = grp.maxOf { it.endMs }
            val len = to - from
            if (to + len > s0.totalMs + 50L) { toast("There is no room after this caption"); return }
            val gid = ids.getAndIncrement()
            mutate { s ->
                val copies = grp.map { it.copy(id = ids.getAndIncrement(), groupId = gid, startMs = it.startMs + len, endMs = it.endMs + len) }
                s.copy(texts = s.texts + copies, selectedTextId = copies.first().id, selectedOverlayId = null, selectedImageId = null)
            }
            return
        }
        mutate { s ->
            val t = s.texts.firstOrNull { it.id == id } ?: return@mutate s
            val len = t.endMs - t.startMs
            val start = (t.startMs + len).coerceAtMost(maxOf(0L, s.totalMs - len))
            val copy = t.copy(id = ids.getAndIncrement(), startMs = start, endMs = start + len)
            s.copy(texts = s.texts + copy, selectedTextId = copy.id, selectedOverlayId = null, selectedImageId = null)
        }
    }

    // --- drag gestures on the timeline (call beginGesture() first; these do not add undo steps themselves)

    /** Moves a text bar, keeping its length. */
    fun moveText(id: Long, startMs: Long) = _state.update { s ->
        s.copy(texts = s.texts.map {
            if (it.id != id) it else {
                val len = it.endMs - it.startMs
                val st = startMs.coerceIn(0L, maxOf(0L, s.totalMs - len))
                it.copy(startMs = st, endMs = st + len)
            }
        })
    }

    /** Changes the start and/or end of a text bar (its left or right handle). */
    fun resizeText(id: Long, startMs: Long, endMs: Long) = _state.update { s ->
        s.copy(texts = s.texts.map {
            if (it.id != id) it else {
                val st = startMs.coerceIn(0L, maxOf(0L, s.totalMs - 300))
                val en = endMs.coerceIn(st + 300, maxOf(st + 300, s.totalMs))
                it.copy(startMs = st, endMs = en)
            }
        })
    }

    fun moveAudio(startMs: Long) = _state.update { s ->
        s.copy(audio = s.audio?.copy(startMs = startMs.coerceIn(0L, maxOf(0L, s.totalMs - 300))))
    }

    fun moveVoice(startMs: Long) = _state.update { s ->
        s.copy(voice = s.voice?.copy(startMs = startMs.coerceIn(0L, maxOf(0L, s.totalMs - 300))))
    }

    fun selectText(id: Long?) = _state.update { it.copy(selectedAudio = false, selectedTextId = id, selectedClipId = null, selectedOverlayId = null, selectedImageId = null) }
    fun removeText(id: Long) = mutate { s ->
        val g = s.texts.firstOrNull { it.id == id }?.groupId ?: 0L          // a word-by-word caption is deleted as a whole group
        s.copy(texts = s.texts.filterNot { it.id == id || (g != 0L && it.groupId == g) }, selectedTextId = null)
    }

    /** A caption change (style / font / colour) is applied to ALL captions, so they stay the same look. */
    private fun updateTextOrCaptions(f: (TextItem) -> TextItem): Boolean {
        val s = _state.value
        val sel = s.texts.firstOrNull { it.id == s.selectedTextId }
        if ((sel == null || sel.kind == TextKind.CAPTION) && s.texts.any { it.kind == TextKind.CAPTION }) {
            mutate { st -> st.copy(texts = st.texts.map { if (it.kind == TextKind.CAPTION) f(it) else it }) }
            return true
        }
        return updateSelectedText(f)
    }
    fun setTextCurve(v: Float) { if (!updateSelectedText { it.copy(curve = v.coerceIn(-1f, 1f)) }) toast("Select a text first") }
    fun setStyle(i: Int) { if (!updateTextOrCaptions { it.copy(styleIndex = i, colorArgb = null) }) toast("Add or select a text first") }
    fun setFont(i: Int) { if (!updateTextOrCaptions { it.copy(fontIndex = i) }) toast("Add or select a text first") }
    fun setColor(argb: Int?) { if (!updateTextOrCaptions { it.copy(colorArgb = argb) }) toast("Add or select a text first") }

    /** Makes caption texts from the speech in the video (server + Gemini). Old captions are replaced. */
    private val capPrefs = app.getSharedPreferences("caption_usage", android.content.Context.MODE_PRIVATE)
    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    private val fillerWords = setOf("um", "umm", "uh", "uhh", "erm", "hmm", "hmmm", "mmm", "ah", "er", "uhm")

    /** Removes filler words (um, uh, hmm...) from a caption text. A line made only of fillers becomes empty. */
    private fun stripFillers(text: String): String =
        text.split(Regex("\\s+")).filter { w -> w.lowercase().trim(',', '.', '!', '?', ';', ':', '-') !in fillerWords }.joinToString(" ")

    /** Free plan: 1 auto caption per day. Pro: unlimited. */
    fun autoCaptions(lang: CaptionLang) {
        val clips = _state.value.clips
        if (clips.isEmpty()) return
        if (!com.clipverse.app.core.pro.ProAccess.isPaidPro && capPrefs.getString("day", "") == today() && capPrefs.getInt("n", 0) >= 1) {
            toast("Free plan: 1 Auto Caption per day. Go Pro for unlimited.")
            return
        }
        viewModelScope.launch {
            toast("${lang.label} captions are being created... this can take a minute")
            try {
                val lines = captions.transcribe(clips, lang).let { all ->
                    if (!capPrefs.getBoolean("nofill", false)) all
                    else all.mapNotNull { l -> stripFillers(l.text).takeIf { it.isNotBlank() }?.let { l.copy(text = it) } }
                }
                if (lines.isEmpty()) { toast("No speech was found in the video"); return@launch }
                captionLangName = lang.label
                mutate { s ->
                    val oldStyle = s.texts.firstOrNull { it.kind == TextKind.CAPTION }
                    val items = buildCaptionItems(lines, s.totalMs, oldStyle?.styleIndex ?: 1, oldStyle?.y ?: 0.62f, oldStyle?.sizeFrac ?: 0.075f, capPrefs.getInt("wpc", 3))
                    s.copy(texts = s.texts.filterNot { it.kind == TextKind.CAPTION } + items)
                }
                capPrefs.edit().putString("day", today()).putInt("n", (if (capPrefs.getString("day", "") == today()) capPrefs.getInt("n", 0) else 0) + 1).apply()
                toast("Captions added. Tap a caption to edit it.")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("Captions failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    /** Language of the captions now on the timeline (for AI Dub): set by Auto Captions, Lyrics and Translate. */
    private var captionLangName = "Urdu"

    /** Auto lyrics: the words of the MUSIC track become captions (same look, word by word), timed with the song. */
    fun autoLyrics(lang: CaptionLang) {
        val s0 = _state.value
        val a = s0.audio ?: run { toast("Add music first (Audio > Music Library)"); return }
        viewModelScope.launch {
            toast("Finding the lyrics... this can take a minute")
            try {
                val lines = captions.transcribeAudio(a, s0.totalMs, lang)
                if (lines.isEmpty()) { toast("No singing was found in the music"); return@launch }
                captionLangName = lang.label
                mutate { s ->
                    val oldStyle = s.texts.firstOrNull { it.kind == TextKind.CAPTION }
                    val items = buildCaptionItems(lines, s.totalMs, oldStyle?.styleIndex ?: 1, oldStyle?.y ?: 0.62f, oldStyle?.sizeFrac ?: 0.075f, capPrefs.getInt("wpc", 3))
                    s.copy(texts = s.texts.filterNot { it.kind == TextKind.CAPTION } + items)
                }
                toast("Lyrics added as captions")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { toast("Lyrics failed: ${e.message ?: "unknown error"}") }
        }
    }

    /** Translates every caption into [to] (e.g. "English", "Urdu", "Roman Urdu", "Hindi"...). Times stay; one undo step. */
    fun translateCaptions(to: String) {
        val caps = _state.value.texts.filter { it.kind == TextKind.CAPTION }
        if (caps.isEmpty()) { toast("Make captions first (Auto Captions)"); return }
        val groups = caps.filter { it.groupId != 0L }.groupBy { it.groupId }
        val keys = groups.keys.toList()
        val words = keys.associateWith { wordsOf(groups.getValue(it)) }
        val plain = caps.filter { it.groupId == 0L }
        val texts = keys.map { k -> words.getValue(k).joinToString(" ") { it.text } } + plain.map { it.text }
        viewModelScope.launch {
            toast("Translating to $to...")
            try {
                val out = captions.translate(texts, to)
                captionLangName = to
                mutate { s ->
                    val made = ArrayList<TextItem>()
                    keys.forEachIndexed { i, gid ->
                        val ws = words.getValue(gid)
                        if (ws.isEmpty()) return@forEachIndexed
                        val parts = out[i].trim().split(Regex("\\s+")).filter { it.isNotBlank() }.ifEmpty { ws.map { it.text } }
                        val start = ws.first().startMs; val end = maxOf(ws.last().endMs, start + 200L)
                        val step = (end - start) / parts.size
                        val nw = parts.mapIndexed { k, t -> CapWord(t, start + step * k, if (k == parts.lastIndex) end else start + step * (k + 1)) }
                        made += groupItems(nw, gid, groups.getValue(gid).first(), s.totalMs, null)
                    }
                    plain.forEachIndexed { j, t -> made += t.copy(text = out[keys.size + j]) }
                    s.copy(texts = s.texts.filterNot { it.kind == TextKind.CAPTION } + made, selectedTextId = null)
                }
                toast("Captions translated to $to")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { toast("Translate failed: ${e.message ?: "unknown error"}") }
        }
    }

    /**
     * AI Dub: the captions (in their language now, e.g. after Translate) are spoken by [voiceIndex] as a new voice track,
     * and the video's own sound is muted. AI voices fall back to the phone voice when today's AI characters are used up.
     */
    fun aiDub(voiceIndex: Int) {
        val caps = _state.value.texts.filter { it.kind == TextKind.CAPTION }
        if (caps.isEmpty()) { toast("Make captions first (Auto Captions), then Translate if you want another language"); return }
        val lines = caps.groupBy { if (it.groupId != 0L) it.groupId else -it.id }.values
            .map { g -> g.minOf { it.startMs } to (if (g.first().groupId != 0L) wordsOf(g).joinToString(" ") { it.text } else g.first().text) }
            .sortedBy { it.first }
        val text = lines.joinToString(". ") { it.second.trim() }.replace(Regex("\\.\\s*\\."), ".")
        val sample = text.filter { !it.isWhitespace() }.take(40)
        val locale = when {
            sample.any { it in '\u0900'..'\u097F' } -> "hi-IN"
            sample.any { it in '\u0600'..'\u06FF' } -> if (captionLangName == "Arabic") "ar-SA" else if (captionLangName == "Persian") "fa-IR" else "ur-PK"
            sample.any { it in '\u0980'..'\u09FF' } -> "bn-IN"
            else -> when (captionLangName) {
                "Roman Urdu", "Hindi", "Urdu" -> "hi-IN"; "Spanish" -> "es-ES"; "Turkish" -> "tr-TR"; "French" -> "fr-FR"; "Indonesian" -> "id-ID"
                else -> "en-US"
            }
        }
        val first = lines.first().first.coerceAtLeast(0L)
        addSpeechTrack(text, locale, voiceIndex, first) { ok ->
            if (ok) {
                mutate { s -> s.copy(clips = s.clips.map { it.copy(volume = 0f) }) }
                toast("AI Dub added. The video's own voice is muted (Volume brings it back).")
            }
        }
    }

    /**
     * CapCut style: 2-3 words at a time; one item per spoken word. Every item shows the whole group, and the word
     * being spoken is marked (hiStart..hiEnd) so it is drawn bigger and in the highlight colour.
     * If the server only sent whole lines, one plain item per line is made instead.
     */
    private fun buildCaptionItems(lines: List<CaptionLine>, total: Long, style: Int, y: Float, size: Float, perGroup: Int): List<TextItem> {
        if (lines.none { it.isWord }) {
            return lines.map {
                TextItem(ids.getAndIncrement(), it.text, TextKind.CAPTION, it.startMs.coerceIn(0L, total),
                    it.endMs.coerceIn(0L, total).coerceAtLeast(it.startMs + 300L), styleIndex = style, sizeFrac = size, y = y)
            }
        }
        val tpl = TextItem(0L, "", TextKind.CAPTION, 0L, 0L, styleIndex = style, sizeFrac = size, y = y)
        return regroup(lines.map { CapWord(it.text, it.startMs, it.endMs) }, perGroup, tpl, total)
    }

    /** Words in time order -> groups of [n] words (a pause over 0.7 s also starts a new group) -> caption items. */
    private fun regroup(words: List<CapWord>, n: Int, tpl: TextItem, total: Long): List<TextItem> {
        val groups = ArrayList<List<CapWord>>()
        var cur = ArrayList<CapWord>()
        for (w in words.sortedBy { it.startMs }) {
            if (cur.isNotEmpty() && (cur.size >= n.coerceIn(1, 3) || w.startMs - cur.last().endMs > 700L)) { groups += cur; cur = ArrayList() }
            cur += w
        }
        if (cur.isNotEmpty()) groups += cur
        return groups.flatMapIndexed { gi, g -> groupItems(g, ids.getAndIncrement(), tpl, total, groups.getOrNull(gi + 1)?.first()?.startMs) }
    }

    /**
     * Items of ONE caption group: one per spoken word (2 steps: pop 1.4x for ~110 ms, then 1.2x). Every item shows the
     * whole group text and marks the spoken word (hiStart..hiEnd). Look and place come from [tpl].
     */
    private fun groupItems(g: List<CapWord>, gid: Long, tpl: TextItem, total: Long, nextGroupStart: Long?): List<TextItem> {
        val out = ArrayList<TextItem>()
        val text = g.joinToString(" ") { it.text }
        var from = 0
        for ((i, w) in g.withIndex()) {
            val start = w.startMs.coerceIn(0L, total)
            var end = if (i < g.lastIndex) g[i + 1].startMs else minOf(w.endMs, nextGroupStart ?: Long.MAX_VALUE)
            end = end.coerceIn(0L, total).coerceAtLeast(start + 120L)
            val popEnd = if (end - start > 260L) start + 110L else end
            fun item(from0: Long, to0: Long, scale: Float) = tpl.copy(
                id = ids.getAndIncrement(), text = text, startMs = from0, endMs = to0, hiStart = from, hiEnd = from + w.text.length,
                hiScale = scale, groupId = gid, wordIndex = i
            )
            out += item(start, popEnd, 1.4f)
            if (popEnd < end) out += item(popEnd, end, 1.2f)
            from += w.text.length + 1
        }
        return out
    }

    private fun wordsOf(items: List<TextItem>): List<CapWord> {
        if (items.isEmpty()) return emptyList()
        val parts = items.first().text.split(' ')
        return items.groupBy { it.wordIndex }.toSortedMap().map { (idx, its) ->
            CapWord(parts.getOrElse(idx) { "" }, its.minOf { it.startMs }, its.maxOf { it.endMs })
        }
    }

    /** The words of one caption group, for the "Edit caption" sheet. */
    fun captionWords(groupId: Long): List<CapWord> =
        wordsOf(_state.value.texts.filter { it.kind == TextKind.CAPTION && it.groupId == groupId })

    /** Applies the edited words of a group (text, start / end). One undo step. */
    fun applyCaptionEdit(groupId: Long, edited: List<CapWord>) = mutate { s ->
        val old = s.texts.filter { it.groupId == groupId }
        if (old.isEmpty()) return@mutate s
        val rest = s.texts.filter { it.groupId != groupId }
        val ws = edited.map { it.copy(text = it.text.replace(" ", "").trim()) }.filter { it.text.isNotEmpty() }.sortedBy { it.startMs }
        if (ws.isEmpty()) return@mutate s.copy(texts = rest, selectedTextId = null)
        val nextStart = rest.filter { it.kind == TextKind.CAPTION && it.startMs >= ws.last().startMs }.minOfOrNull { it.startMs }
        val items = groupItems(ws, groupId, old.first(), s.totalMs, nextStart)
        s.copy(texts = rest + items, selectedTextId = items.first().id)
    }

    /** 1, 2 or 3 words per caption: all auto captions are grouped again (look and place stay the same). */
    fun setWordsPerCaption(n: Int) {
        val k = n.coerceIn(1, 3)
        capPrefs.edit().putInt("wpc", k).apply()
        mutate { s ->
            val caps = s.texts.filter { it.kind == TextKind.CAPTION && it.groupId != 0L }
            if (caps.isEmpty()) return@mutate s
            val words = caps.groupBy { it.groupId }.values.flatMap { wordsOf(it) }
            val rest = s.texts.filterNot { t -> caps.any { it.id == t.id } }
            s.copy(texts = rest + regroup(words, k, caps.first(), s.totalMs), selectedTextId = null)
        }
    }

    /** Position (Top 0.18 / Middle 0.5 / Bottom 0.82) for all captions. */
    fun setCaptionPosition(y: Float) = mutate { s -> s.copy(texts = s.texts.map { if (it.kind == TextKind.CAPTION) it.copy(y = y) else it }) }
    /** Font size for all captions (fraction of the short side). */
    fun setCaptionSize(f: Float) = mutate { s -> s.copy(texts = s.texts.map { if (it.kind == TextKind.CAPTION) it.copy(sizeFrac = f) else it }) }

    // ------------------------------------------------------------ filters / overlays

    fun rotate() {
        com.clipverse.app.core.util.CrashReport.crumb("rotate")
        mutate { it.copy(rotation = (it.rotation + 90) % 360) }
    }

    /** Transform: one fixed zoom / move for the whole clip (replaces its zoom keyframes). 100%, centre = no keyframe. One undo step. */
    fun setClipXf(id: Long, xf: ClipKf) = mutate { s ->
        val plain = kotlin.math.abs(xf.scale - 1f) < 0.005f && kotlin.math.abs(xf.x) < 0.002f && kotlin.math.abs(xf.y) < 0.002f
        s.copy(clips = s.clips.map { c -> if (c.id == id) c.copy(keyframes = if (plain) emptyList() else listOf(ClipKf(0L, xf.scale, xf.x, xf.y))) else c })
    }
    /**
     * New frame shape. If the video does not have that shape (a landscape video in 9:16, a portrait video in 16:9) and the picture
     * would be cut (Fill), the whole picture is shown instead with a blurred background, so nothing of the video is lost.
     * Fill can still be chosen in the Crop sheet.
     */
    fun setCrop(c: String) = mutate { s ->
        val target = cropAspect(c)
        val first = s.clips.firstOrNull()
        val own = first?.let { val a = it.width.toFloat() / it.height.coerceAtLeast(1); if (s.rotation % 180 != 0) 1f / a else a }
        val differs = target != null && own != null && kotlin.math.abs(target - own) > 0.05f
        s.copy(crop = c, fitMode = if (differs && s.fitMode == 0) 1 else s.fitMode)
    }

    /** Template = filter + title + sticker (+ optional crop) in one tap. */
    /**
     * A template is a real edit (like CapCut): the video is cut into pieces of [EditorTemplate.cutMs], every cut gets the
     * template's transition, every piece its camera motion, the first piece an In animation, plus the filter, the title
     * (animated) and the sticker. One undo step brings everything back.
     */
    fun applyTemplate(t: EditorTemplate, positionMs: Long) {
        val st = _state.value
        if (st.clips.isEmpty()) { toast("Add a video first"); return }
        val total = st.totalMs
        // cut points (not inside the first / last 400 ms of a clip, at most 40 pieces)
        val times = ArrayList<Long>()
        if (t.cutMs > 0L) {
            var at = t.cutMs
            while (at < total - 400L && times.size < 40) { times += at; at += t.cutMs }
        }
        val cutClips = if (times.isEmpty()) st.clips else splitClipsAt(st.clips, times)
        val last = cutClips.lastIndex
        val pieces = cutClips.mapIndexed { i, c ->
            var x = c.copy(filter = 0)
            if (t.transition != 0 && i < last) x = x.copy(transition = t.transition, transitionMs = if (t.cutMs in 1L..900L) 300L else 600L)
            if (t.motion != 0 && c.keyframes.isEmpty()) x = x.copy(keyframes = motionKeyframes(if (t.motion == 1 && i % 2 == 1) 2 else t.motion, x.timelineMs), motion = t.motion)
            if (i == 0 && t.animIn != null) x = x.copy(animIn = ClipAnims.valid(t.animIn), animInMs = ClipAnims.DEFAULT_MS)
            x
        }
        val end = minOf(total, positionMs + 3000).coerceAtLeast(positionMs + 500)
        val title = TextItem(
            id = ids.getAndIncrement(), text = t.title, kind = TextKind.TEXT, startMs = positionMs, endMs = end,
            styleIndex = t.titleStyle, sizeFrac = 0.09f, y = 0.2f, animIn = t.textAnim, animOut = 1
        )
        val sticker = TextItem(
            id = ids.getAndIncrement(), text = t.sticker, kind = TextKind.STICKER, startMs = positionMs, endMs = end,
            sizeFrac = 0.16f, y = 0.75f, animIn = 2, animLoop = 1
        )
        mutate {
            it.copy(
                clips = pieces,
                filterIndex = t.filterIndex, filterIntensity = t.intensity,
                crop = if (t.crop != "orig") t.crop else it.crop,
                texts = it.texts + title + sticker,
                selectedClipId = null, selectedTextId = null
            )
        }
        toast(if (times.isEmpty()) "\"${t.name}\" applied" else "\"${t.name}\" applied: ${pieces.size} pieces with transitions")
    }

    /**
     * Auto Reframe 9:16 (real): the picture becomes portrait and every wide clip moves left / right by itself so the
     * person stays in the frame (ML Kit finds the person in a frame every 0.4 s, on the phone).
     */
    fun autoReframe() {
        val st = _state.value
        if (st.clips.isEmpty()) { toast("Add a video first"); return }
        aiRun("Auto Reframe") { status ->
            val app = getApplication<Application>()
            val target = 9f / 16f
            val wide = st.clips.filter { max(1, it.width).toFloat() / max(1, it.height) > target * 1.05f }
            val found = HashMap<Long, List<ClipKf>>()
            for ((n, c) in wide.withIndex()) {
                val k = SubjectReframe.keyframes(app, c, target) { p -> status("clip ${n + 1} of ${wide.size} - $p%") }
                if (k.isNotEmpty()) found[c.id] = k
            }
            mutate { s -> s.copy(crop = "9:16", clips = s.clips.map { c -> found[c.id]?.let { c.copy(keyframes = it, motion = 0) } ?: c }) }
            toast(when {
                wide.isEmpty() -> "Reframed to 9:16"
                found.isEmpty() -> "Reframed to 9:16 (no person found, centre kept)"
                else -> "Reframed to 9:16 - the person stays in the picture"
            })
        }
    }

    /**
     * Motion tracking: the selected text / sticker follows the thing under it while it is on screen.
     * The path is saved on the item (preview and export both use it).
     */
    fun trackText(id: Long) {
        val st = _state.value
        val t = st.texts.firstOrNull { it.id == id } ?: run { toast("Select a text or sticker first"); return }
        if (st.clips.isEmpty()) { toast("Add a video first"); return }
        aiRun("Tracking") { status ->
            val app = getApplication<Application>()
            val path = MotionTracker.track(app, st.clips, outputAspect(st), t.startMs, t.endMs, t.x, t.y) { p -> status("$p%") }
            if (path.size < 3) { toast("Nothing to follow here. Put the text on the thing that moves and try again."); return@aiRun }
            mutate { s -> s.copy(texts = s.texts.map { if (it.id == id) it.copy(track = path) else it }) }
            toast("Tracking done - it follows the object now")
        }
    }

    fun clearTrack(id: Long) = mutate { s -> s.copy(texts = s.texts.map { if (it.id == id) it.copy(track = null) else it }) }

    /** Generate media (on the phone): photos become video clips with camera motion (zoom in / out, pan), like AI Lab. */
    fun generateFromPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        aiRun("Generate media") { status ->
            val app = getApplication<Application>()
            val made = ArrayList<Clip>()
            val moves = listOf(1, 2, 3, 4, 1, 2)
            for ((i, u) in uris.take(20).withIndex()) {
                status("photo ${i + 1} of ${minOf(uris.size, 20)}")
                val v = ImageToVideo.make(app, u) ?: continue
                val c = withContext(Dispatchers.IO) { readClip(v) } ?: continue
                val clip = c.copy(endMs = minOf(3_000L, c.sourceDurationMs))
                val kind = moves[i % moves.size]
                made += clip.copy(keyframes = motionKeyframes(kind, clip.timelineMs), motion = kind,
                    transition = if (i < uris.size - 1) 5 else 0)
            }
            if (made.isEmpty()) { toast("The photos could not be used"); return@aiRun }
            mutate { s ->
                val before = s.clips
                // the cut before the new clips gets a soft fade too
                val fixed = if (before.isNotEmpty()) before.dropLast(1) + before.last().copy(transition = 5) else before
                s.copy(clips = fixed + made, selectedClipId = made.last().id, selectedTextId = null, selectedImageId = null, selectedOverlayId = null)
            }
            toast("${made.size} photo clip(s) with motion added")
        }
    }

    /** kind: 0 brightness, 1 contrast, 2 saturation; v in -1..1 */
    fun setAdjust(kind: Int, v: Float) = mutate("adj$kind") {
        when (kind) {
            0 -> it.copy(adjBrightness = v.coerceIn(-1f, 1f))
            1 -> it.copy(adjContrast = v.coerceIn(-1f, 1f))
            2 -> it.copy(adjSaturation = v.coerceIn(-1f, 1f))
            3 -> it.copy(adjWarmth = v.coerceIn(-1f, 1f))
            4 -> it.copy(adjTint = v.coerceIn(-1f, 1f))
            5 -> it.copy(adjHue = v.coerceIn(-1f, 1f))
            6 -> it.copy(adjSharpen = v.coerceIn(0f, 1f))
            7 -> it.copy(adjHighlights = v.coerceIn(-1f, 1f))
            8 -> it.copy(adjShadows = v.coerceIn(-1f, 1f))
            9 -> it.copy(adjFade = v.coerceIn(0f, 1f))
            10 -> it.copy(adjVignette = v.coerceIn(0f, 1f))
            else -> it.copy(adjGrain = v.coerceIn(0f, 1f))
        }
    }
    /** Auto Enhance: measures a few frames and sets Brightness / Contrast / Saturation / Warmth (still editable). */
    fun autoEnhance() {
        val clips = _state.value.clips
        if (clips.isEmpty()) { toast("Add a clip first"); return }
        toast("Auto Enhance...")
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { AutoEnhance.analyze(getApplication(), clips) }.getOrNull() }
            if (r == null) { toast("Could not read the picture"); return@launch }
            mutate { it.copy(adjBrightness = r[0], adjContrast = r[1], adjSaturation = r[2], adjWarmth = r[3]) }
            toast("Auto Enhance applied. Fine-tune with the sliders.")
        }
    }

    fun resetAdjust() = mutate { it.copy(adjBrightness = 0f, adjContrast = 0f, adjSaturation = 0f, adjWarmth = 0f, adjTint = 0f, adjHue = 0f,
        adjSharpen = 0f, adjHighlights = 0f, adjShadows = 0f, adjFade = 0f, adjVignette = 0f, adjGrain = 0f) }

    fun setFitMode(mode: Int) = mutate { it.copy(fitMode = mode.coerceIn(0, fitNames.lastIndex)) }
    fun setClipFx(id: Long, fx: Int) = updateClip(id) { it.copy(fx = fx.coerceIn(0, fxNames.lastIndex)) }

    // ------------------------------------------------------------ clip animations (In / Out / Combo)

    /** [slot] 0 = In, 1 = Out, 2 = Combo (the same animation at the start and the end). [anim] null = none. */
    fun setClipAnim(id: Long, slot: Int, anim: String?) = updateClip(id) { c ->
        val a = ClipAnims.valid(anim)
        when (slot) {
            0 -> c.copy(animIn = a)
            1 -> c.copy(animOut = a)
            else -> c.copy(animIn = a, animOut = a, animOutMs = if (c.animInMs > 0) c.animInMs else c.animOutMs)
        }
    }

    /** Library effect on a clip ([all] = on every clip). */
    fun setClipEffect(id: Long, fx: String?, all: Boolean) = mutate { s ->
        val v = FxLibrary.valid(fx)
        s.copy(clips = s.clips.map { if (all || it.id == id) it.copy(fxLib = v) else it })
    }
    fun setClipEffectAmount(id: Long, amount: Float, all: Boolean) = mutate("fxamt$id") { s ->
        s.copy(clips = s.clips.map { if (all || it.id == id) it.copy(fxAmount = amount.coerceIn(0.05f, 1f)) else it })
    }

    /** Mask of a clip. [key] merges a slider drag into one undo step. */
    fun setClipMask(id: Long, key: String? = null, f: (Clip) -> Clip) = updateClip(id, key?.let { "mask$id-$it" }, f)

    fun setClipAnimMs(id: Long, slot: Int, ms: Long) = updateClip(id, "animms$id-$slot") { c ->
        val m = ms.coerceIn(ClipAnims.MIN_MS, ClipAnims.MAX_MS)
        when (slot) {
            0 -> c.copy(animInMs = m)
            1 -> c.copy(animOutMs = m)
            else -> c.copy(animInMs = m, animOutMs = m)
        }
    }

    // ------------------------------------------------------------ transitions (Version 19)

    /** The cut (id of the clip BEFORE it) that is nearest to [positionMs], or null with fewer than 2 clips. */
    fun nearestCutClipId(positionMs: Long): Long? {
        val clips = _state.value.clips
        var acc = 0L
        var best: Long? = null
        var bestD = Long.MAX_VALUE
        for (i in 0 until clips.size - 1) {
            acc += clips[i].timelineMs
            val d = kotlin.math.abs(acc - positionMs)
            if (d < bestD) { bestD = d; best = clips[i].id }
        }
        return best
    }

    /** Transition [kind] at the cut after clip [clipId]; [all] = on every cut. */
    fun setTransition(clipId: Long, kind: Int, all: Boolean) = mutate { s ->
        val last = s.clips.lastIndex
        s.copy(clips = s.clips.mapIndexed { i, c ->
            if (i < last && (all || c.id == clipId)) c.copy(transition = if (hasTransition(kind)) kind else 0) else c
        })
    }

    /** Duration of the transition (100 .. 1200 ms); slider drags are one undo step. */
    fun setTransitionDuration(clipId: Long, ms: Long, all: Boolean) = mutate("trdur") { s ->
        val last = s.clips.lastIndex
        s.copy(clips = s.clips.mapIndexed { i, c ->
            if (i < last && (all || c.id == clipId)) c.copy(transitionMs = ms.coerceIn(TRANSITION_MIN_MS, TRANSITION_MAX_MS)) else c
        })
    }

    /** "Apply to all" switched on: the transition and duration of this cut go to every cut. */
    fun applyTransitionToAll(clipId: Long) = mutate { s ->
        val src = s.clips.firstOrNull { it.id == clipId } ?: return@mutate s
        val last = s.clips.lastIndex
        s.copy(clips = s.clips.mapIndexed { i, c -> if (i < last) c.copy(transition = src.transition, transitionMs = src.transitionMs) else c })
    }
    fun setClipEq(id: Long, eq: Int) = updateClip(id) { it.copy(eq = eq.coerceIn(0, eqNames.lastIndex)) }

    /** Imports a .cube LUT: the file is copied into app storage and used as a colour look for the whole video. */
    fun setLut(uri: Uri?) {
        if (uri == null) { mutate { it.copy(lutPath = null, lutName = "") }; return }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val made = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(EditorFiles.dir(ctx), "lut_${System.currentTimeMillis()}.cube")
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { i.copyTo(it) } }
                    if (LutLoader.load(out.absolutePath) == null) { out.delete(); null } else out
                }.getOrNull()
            }
            if (made == null) { toast("This is not a valid .cube LUT file"); return@launch }
            mutate { it.copy(lutPath = made.absolutePath, lutName = "LUT") }
            toast("LUT applied")
        }
    }

    /** Keyframe of the main clip at the playhead: sets / replaces it with the given zoom and move. */
    fun setClipKeyframe(id: Long, relMs: Long, scale: Float, x: Float, y: Float) = updateClip(id) { c ->
        val t = relMs.coerceIn(0L, maxOf(0L, c.timelineMs))
        val others = c.keyframes.filter { kotlin.math.abs(it.tMs - t) > 80L }
        c.copy(keyframes = (others + ClipKf(t, scale.coerceIn(1f, 3f), x.coerceIn(-0.5f, 0.5f), y.coerceIn(-0.5f, 0.5f))).sortedBy { it.tMs }, motion = 0)
    }
    fun removeClipKeyframe(id: Long, relMs: Long) = updateClip(id) { c -> c.copy(keyframes = c.keyframes.filter { kotlin.math.abs(it.tMs - relMs) > 80L }, motion = 0) }
    fun clearClipKeyframes(id: Long) = updateClip(id) { it.copy(keyframes = emptyList(), motion = 0) }

    /** "+": appends another video clip at the end of the main timeline. */
    fun addClip(uri: Uri) = addMedia(listOf(uri))

    /** Videos and photos (any number, in the order picked). A photo becomes a 5 s clip that can be dragged longer. */
    // ---- Landscape Media panel: what was imported there (drag it onto the timeline or tap it to add it)
    class BinItem(val uri: Uri, val isImage: Boolean)
    val mediaBin = androidx.compose.runtime.mutableStateListOf<BinItem>()

    fun addToBin(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            for (u in uris) {
                if (mediaBin.any { it.uri == u }) continue
                val img = withContext(Dispatchers.IO) { try { ImageToVideo.isImage(ctx, u) } catch (_: Exception) { false } }
                mediaBin.add(BinItem(u, img))
            }
            toast("Added to Media: drag it to the timeline or tap it")
        }
    }

    /** A video / photo goes onto the MAIN track at [atMs] (at the nearest cut), like dropping it there. */
    fun insertMediaAt(uri: Uri, atMs: Long) {
        com.clipverse.app.core.util.CrashReport.crumb("insertMediaAt")
        viewModelScope.launch {
            val clips = loadMedia(listOf(uri))
            if (clips.isEmpty()) { toast("The video could not be loaded"); return@launch }
            mutate { s ->
                var acc = 0L
                var idx = s.clips.size
                for ((i, c) in s.clips.withIndex()) {
                    if (atMs < acc + c.timelineMs / 2) { idx = i; break }
                    acc += c.timelineMs
                }
                val list = s.clips.toMutableList().apply { addAll(idx, clips) }
                s.copy(clips = list, selectedClipId = clips.last().id, selectedTextId = null, selectedImageId = null, selectedOverlayId = null)
            }
        }
    }

    /** New clips for the main track at the cut nearest to [atMs] (at the very start: after the last clip). [onPlace] gets the time where they begin. */
    fun addMediaAt(uris: List<Uri>, atMs: Long, onPlace: (Long) -> Unit) {
        com.clipverse.app.core.util.CrashReport.crumb("addMediaAt")
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val new = loadMedia(uris)
            if (new.isEmpty()) { toast("The video could not be loaded"); return@launch }
            var begins = 0L
            mutate { s ->
                var acc = 0L
                var idx = s.clips.size
                if (atMs > 100L) for ((i, c) in s.clips.withIndex()) {
                    if (atMs < acc + c.timelineMs / 2) { idx = i; break }
                    acc += c.timelineMs
                } else acc = s.totalMs
                begins = acc
                s.copy(clips = s.clips.toMutableList().apply { addAll(idx, new) }, selectedClipId = new.first().id, selectedTextId = null, selectedImageId = null, selectedOverlayId = null, selectedAudio = false)
            }
            onPlace(begins)
        }
    }

    fun addMedia(uris: List<Uri>) {
        com.clipverse.app.core.util.CrashReport.crumb("addMedia")
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val clips = loadMedia(uris)
            if (clips.isEmpty()) { toast("The video could not be loaded"); return@launch }
            mutate { s -> s.copy(clips = s.clips + clips, selectedClipId = clips.last().id, selectedTextId = null, selectedImageId = null, selectedOverlayId = null) }
        }
    }

    /** A stock photo (5 s clip) or video from Pixabay: downloaded into the app, then added to the end of the main timeline. */
    fun addStock(url: String, isVideo: Boolean) {
        viewModelScope.launch {
            toast(if (isVideo) "Downloading the video..." else "Downloading the photo...")
            val ctx = getApplication<Application>()
            val tmp = File(ctx.cacheDir, "stock_${System.currentTimeMillis()}.${if (isVideo) "mp4" else "jpg"}")
            if (!GifApi.download(url, tmp)) { tmp.delete(); toast("The download failed. Check your internet."); return@launch }
            val src = if (isVideo) Uri.fromFile(tmp) else ImageToVideo.make(ctx, Uri.fromFile(tmp))
            val c = src?.let { withContext(Dispatchers.IO) { readClip(it) } }
            if (c == null) { toast("This item could not be loaded"); return@launch }
            val clip = if (isVideo) c else c.copy(endMs = minOf(ImageToVideo.DEFAULT_MS, c.sourceDurationMs))
            mutate { s -> s.copy(clips = s.clips + clip, selectedClipId = clip.id, selectedTextId = null, selectedImageId = null, selectedOverlayId = null) }
            toast("Added")
        }
    }

    private suspend fun loadMedia(uris: List<Uri>): List<Clip> {
        val ctx = getApplication<Application>()
        val out = ArrayList<Clip>()
        var failed = 0
        for (u in uris) {
            val photo = ImageToVideo.isImage(ctx, u)
            if (photo) toast("Preparing your photo...")
            val src = if (photo) ImageToVideo.make(ctx, u) else u
            val c = src?.let { withContext(Dispatchers.IO) { readClip(it) } }
            if (c == null) failed++
            else out += if (photo) c.copy(endMs = minOf(ImageToVideo.DEFAULT_MS, c.sourceDurationMs)) else c
        }
        if (failed > 0 && out.isNotEmpty()) toast("$failed item(s) could not be loaded")
        return out
    }

    /** First clip (already a video file; [firstIsPhoto] = it came from a photo) plus the other picked items, in order. */
    fun addInitial(first: Uri, firstIsPhoto: Boolean, extras: List<Uri>) {
        viewModelScope.launch {
            val c0 = withContext(Dispatchers.IO) { readClip(first) }
            val rest = loadMedia(extras)
            val all = listOfNotNull(c0?.let { if (firstIsPhoto) it.copy(endMs = minOf(ImageToVideo.DEFAULT_MS, it.sourceDurationMs)) else it }) + rest
            if (all.isEmpty()) { toast("The video could not be loaded"); return@launch }
            mutate { it.copy(clips = it.clips + all) }
        }
    }

    /** Version 33: the filter goes on ONE clip: the selected one, or the clip under the playhead. */
    fun setFilter(i: Int, positionMs: Long) {
        val id = targetClip(positionMs)?.id ?: return
        mutate { s -> s.copy(clips = s.clips.map { if (it.id == id) it.copy(filter = if (i <= 0) -1 else i, filterAmt = 1f) else it }, selectedClipId = id) }
    }
    fun setFilterIntensity(v: Float, positionMs: Long) {
        val id = targetClip(positionMs)?.id ?: return
        mutate("intensity") { s -> s.copy(clips = s.clips.map { c ->
            if (c.id != id) c else if (c.filter == 0) c.copy(filter = if (s.filterIndex > 0) s.filterIndex else -1, filterAmt = v) else c.copy(filterAmt = v)
        }) }
    }
    fun toggleMirror() {
        com.clipverse.app.core.util.CrashReport.crumb("toggleMirror")
        mutate { it.copy(mirror = !it.mirror) }
    }

    // ------------------------------------------------------------ picture overlays (photos on top of the video)

    /** Copies the picked picture into the app (upright, max 1600 px, PNG keeps transparency). Returns file + size. */
    private fun importPicture(uri: Uri): Triple<File, Int, Int>? = runCatching {
        val ctx = getApplication<Application>()
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 3200 || bounds.outHeight / sample > 3200) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) } ?: return null
        // camera photos store their turn in EXIF: apply it so the picture is upright everywhere
        val turn = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            when (android.media.ExifInterface(ins).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val side = maxOf(bmp.width, bmp.height).toFloat()
        val k = if (side > 1600f) 1600f / side else 1f
        if (turn != 0f || k != 1f) {
            val mx = android.graphics.Matrix().apply { postScale(k, k); postRotate(turn) }
            bmp = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mx, true)
        }
        val png = bounds.outMimeType == "image/png"
        val out = File(EditorFiles.dir(ctx), "overlay_${System.currentTimeMillis()}_${ids.getAndIncrement()}." + if (png) "png" else "jpg")
        java.io.FileOutputStream(out).use {
            bmp.compress(if (png) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 92, it)
        }
        Triple(out, bmp.width, bmp.height)
    }.getOrNull()

    fun addImage(uri: Uri, atMs: Long, cover: Boolean = false) {
        com.clipverse.app.core.util.CrashReport.crumb("addImage")
        viewModelScope.launch {
            val made = withContext(Dispatchers.IO) { importPicture(uri) }
            if (made == null) { toast("The picture could not be loaded"); return@launch }
            mutate { s ->
                val start = atMs.coerceIn(0L, maxOf(0L, s.totalMs - 500L))
                val end = minOf(start + 3000L, maxOf(start + 500L, s.totalMs))
                // a frame or a light leak of a pack that has (about) the shape of the film goes over all of it
                val k = MyFx.cover(made.second, made.third, outputAspect(s)); val same = cover && made.third / made.second.toFloat() * outputAspect(s) * k < 1.25f && k < 1.25f
                val layer = ImageLayer(ids.getAndIncrement(), Uri.fromFile(made.first), made.second, made.third, start, if (same) s.totalMs else end, scale = if (same) k else 0.45f)
                s.copy(
                    images = s.images + layer, selectedImageId = layer.id,
                    selectedClipId = null, selectedTextId = null, selectedOverlayId = null
                )
            }
        }
    }

    /** A GIF chosen in the GIF search: downloaded, then added like a GIF from the phone. */
    fun addGifFromUrl(url: String, atMs: Long) {
        viewModelScope.launch {
            toast("Adding GIF...")
            val ctx = getApplication<Application>()
            val tmp = File(ctx.cacheDir, "gif_dl_${System.currentTimeMillis()}.gif")
            if (!GifApi.download(url, tmp)) { toast("The GIF could not be downloaded"); return@launch }
            addGif(Uri.fromFile(tmp), atMs)
        }
    }

    /** An animated GIF sticker: the file is copied into app storage and kept as a GIF. */
    fun addGif(uri: Uri, atMs: Long) {
        viewModelScope.launch {
            val made = withContext(Dispatchers.IO) {
                runCatching {
                    val ctx = getApplication<Application>()
                    val out = File(EditorFiles.dir(ctx), "gif_${System.currentTimeMillis()}_${ids.getAndIncrement()}.gif")
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { i.copyTo(it) } }
                    val g = GifFrames.open(out)
                    if (g == null) { out.delete(); null } else Triple(out, g.width, g.height)
                }.getOrNull()
            }
            if (made == null) { toast("This GIF could not be loaded"); return@launch }
            mutate { s ->
                val start = atMs.coerceIn(0L, maxOf(0L, s.totalMs - 500L))
                val end = minOf(start + 3000L, maxOf(start + 500L, s.totalMs))
                val layer = ImageLayer(ids.getAndIncrement(), Uri.fromFile(made.first), made.second, made.third, start, end, scale = 0.3f, animated = true)
                s.copy(images = s.images + layer, selectedImageId = layer.id, selectedClipId = null, selectedTextId = null, selectedOverlayId = null)
            }
        }
    }

    /** Built-in animated sticker: an emoji that keeps moving (pulse / shake / float). */
    fun addAnimatedEmoji(emoji: String, loop: Int, positionMs: Long) {
        val id = addText(emoji, TextKind.STICKER, positionMs)
        mutate { s -> s.copy(texts = s.texts.map { if (it.id == id) it.copy(animIn = 2, animLoop = loop) else it }) }
    }

    fun replaceImage(id: Long, uri: Uri) {
        viewModelScope.launch {
            val made = withContext(Dispatchers.IO) { importPicture(uri) }
            if (made == null) { toast("The picture could not be loaded"); return@launch }
            mutate { s -> s.copy(images = s.images.map { if (it.id == id) it.copy(uri = Uri.fromFile(made.first), width = made.second, height = made.third, animated = false) else it }) }
        }
    }

    fun selectImage(id: Long?) = _state.update {
        it.copy(selectedAudio = false, selectedImageId = id, selectedClipId = null, selectedTextId = null, selectedOverlayId = null)
    }

    private fun updateImage(id: Long, f: (ImageLayer) -> ImageLayer) = mutate { s ->
        s.copy(images = s.images.map { if (it.id == id) f(it) else it })
    }

    fun removeImage(id: Long) = mutate { s -> s.copy(images = s.images.filterNot { it.id == id }, selectedImageId = null) }

    fun duplicateImage(id: Long) = mutate { s ->
        val l = s.images.firstOrNull { it.id == id } ?: return@mutate s
        val copy = l.copy(id = ids.getAndIncrement(), x = (l.x + 0.06f).coerceAtMost(1f), y = (l.y + 0.06f).coerceAtMost(1f))
        s.copy(images = s.images + copy, selectedImageId = copy.id)
    }

    /** Cuts the picture's bar in two at the playhead. */
    fun splitImage(id: Long, positionMs: Long) {
        val l = _state.value.images.firstOrNull { it.id == id } ?: return
        if (positionMs < l.startMs + 300L || positionMs > l.endMs - 300L) { toast("Move the playhead inside the picture's bar"); return }
        mutate { s ->
            val second = l.copy(id = ids.getAndIncrement(), startMs = positionMs)
            s.copy(
                images = s.images.flatMap { if (it.id == id) listOf(it.copy(endMs = positionMs), second) else listOf(it) },
                selectedImageId = second.id
            )
        }
    }

    fun setImageOpacity(id: Long, v: Float) = mutate("op$id") { s -> s.copy(images = s.images.map { if (it.id == id) it.copy(opacity = v.coerceIn(0.05f, 1f)) else it }) }
    fun setImageMask(id: Long, mask: Int) = updateImage(id) { it.copy(mask = mask) }
    fun rotateImage90(id: Long) = updateImage(id) { it.copy(rotation = ((it.rotation + 90f) % 360f)) }
    fun flipImage(id: Long) = updateImage(id) { it.copy(flipH = !it.flipH) }
    fun resetImage(id: Long) = updateImage(id) { it.copy(x = 0.5f, y = 0.5f, scale = 0.45f, rotation = 0f, opacity = 1f, flipH = false, mask = 0) }

    // --- gestures (call beginGesture() first)

    fun moveImage(id: Long, startMs: Long) = _state.update { s ->
        val l = s.images.firstOrNull { it.id == id } ?: return@update s
        val len = l.endMs - l.startMs
        val st = startMs.coerceIn(0L, maxOf(0L, s.totalMs - len))
        s.copy(images = s.images.map { if (it.id == id) it.copy(startMs = st, endMs = st + len) else it })
    }

    fun resizeImageBar(id: Long, newStartMs: Long, newEndMs: Long) = _state.update { s ->
        val l = s.images.firstOrNull { it.id == id } ?: return@update s
        val st = newStartMs.coerceIn(0L, l.endMs - 300L)
        val en = newEndMs.coerceIn(st + 300L, maxOf(st + 300L, s.totalMs))
        s.copy(images = s.images.map { if (it.id == id) it.copy(startMs = st, endMs = en) else it })
    }

    /** Finger drag / pinch / twist on the preview: dx, dy = fractions of the frame, zoom = multiplier, turn = degrees. */
    fun transformImage(id: Long, dx: Float, dy: Float, zoom: Float, turn: Float) = _state.update { s ->
        s.copy(images = s.images.map {
            if (it.id != id) it else {
                var r = (it.rotation + turn) % 360f
                if (r < 0f) r += 360f
                it.copy(
                    x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f),
                    scale = (it.scale * zoom).coerceIn(0.05f, 4f), rotation = r
                )
            }
        })
    }

    fun scaleImage(id: Long, dScale: Float) = _state.update { s ->
        s.copy(images = s.images.map { if (it.id == id) it.copy(scale = (it.scale + dScale).coerceIn(0.05f, 4f)) else it })
    }

    // ------------------------------------------------------------ video overlay (picture-in-picture)

    private fun updateOverlay(id: Long, f: (OverlayClip) -> OverlayClip) = mutate { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) f(it) else it })
    }

    /** Adds [uri] as a new overlay video layer starting at [atMs] (up to [TimelineLayout.MaxOverlays] layers). */
    fun addOverlay(uri: Uri, atMs: Long, fx: MyFx.Kind? = null) {
        com.clipverse.app.core.util.CrashReport.crumb("addOverlay")
        if (_state.value.overlays.size >= TimelineLayout.MaxOverlays) { toast("Up to ${TimelineLayout.MaxOverlays} video layers"); return }
        viewModelScope.launch {
            val c = withContext(Dispatchers.IO) { readClip(uri) }
            if (c == null) { toast("The video could not be loaded"); return@launch }
            mutate { s ->
                val start = atMs.coerceIn(0L, maxOf(0L, s.totalMs - 300))
                val len = minOf(c.sourceDurationMs, maxOf(300L, s.totalMs - start))
                val o = OverlayClip(
                    ids.getAndIncrement(), uri, c.sourceDurationMs, 0L, len, c.width, c.height, timelineStartMs = start,
                    scale = when (fx) {
                        MyFx.Kind.SCREEN, MyFx.Kind.VIDEO -> MyFx.cover(c.width, c.height, outputAspect(s)).coerceAtMost(4f)      // over the whole picture
                        MyFx.Kind.GREEN, MyFx.Kind.BLUE -> 1f
                        else -> 0.5f - 0.08f * s.overlays.size
                    },
                    blend = if (fx == MyFx.Kind.SCREEN) 1 else 0, chroma = fx == MyFx.Kind.GREEN || fx == MyFx.Kind.BLUE, chromaKey = if (fx == MyFx.Kind.BLUE) 1 else 0
                )
                s.copy(
                    overlays = s.overlays + o,
                    selectedOverlayId = o.id, selectedImageId = null, selectedClipId = null, selectedTextId = null
                )
            }
        }
    }

    fun replaceOverlay(id: Long, uri: Uri) {
        viewModelScope.launch {
            val c = withContext(Dispatchers.IO) { readClip(uri) }
            if (c == null) { toast("The video could not be loaded"); return@launch }
            mutate { s ->
                s.copy(overlays = s.overlays.map {
                    if (it.id != id) it else {
                        val len = minOf(c.sourceDurationMs, (it.lengthMs * it.speed).toLong().coerceAtLeast(300L))
                        it.copy(uri = uri, sourceDurationMs = c.sourceDurationMs, startMs = 0L, endMs = len, width = c.width, height = c.height)
                    }
                })
            }
        }
    }

    fun selectOverlay(id: Long) = _state.update {
        if (it.overlays.none { o -> o.id == id }) it
        else it.copy(selectedAudio = false, selectedOverlayId = id, selectedImageId = null, selectedClipId = null, selectedTextId = null)
    }

    fun removeOverlay(id: Long) {
        com.clipverse.app.core.util.CrashReport.crumb("removeOverlay")
        mutate { it.copy(overlays = it.overlays.filterNot { o -> o.id == id }, selectedOverlayId = null) }
    }

    fun toggleOverlayMute(id: Long) = updateOverlay(id) { it.copy(volume = if (it.volume == 0f) 1f else 0f) }

    fun resetOverlayLook(id: Long) = updateOverlay(id) { it.copy(x = 0.5f, y = 0.5f, scale = 0.5f, rotation = 0f, opacity = 1f, flipH = false, fadeInMs = 0L, fadeOutMs = 0L, keyframes = emptyList()) }

    /** With keyframes, the opacity is written into the keyframe at [atMs]; otherwise it is the fixed opacity. */
    fun setOverlayOpacity(id: Long, v: Float, atMs: Long = 0L) = mutate("ovop$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.withEdit(atMs) { l -> l.copy(opacity = v.coerceIn(0.05f, 1f)) } else it })
    }

    // --- speed / mask / green screen / animation / keyframes

    fun setOverlaySpeed(id: Long, v: Float) = mutate { s ->
        s.copy(overlays = s.overlays.map { o ->
            if (o.id != id) o else {
                val sp = v.coerceIn(0.25f, 4f)
                val room = (s.totalMs - o.timelineStartMs).coerceAtLeast(300L)        // the bar must stay inside the video
                val maxSpan = (room * sp).toLong().coerceAtLeast(300L)
                o.copy(speed = sp, endMs = o.startMs + minOf(o.endMs - o.startMs, maxSpan))
            }
        })
    }

    fun setOverlayBlend(id: Long, mode: Int) = updateOverlay(id) { it.copy(blend = mode.coerceIn(0, blendNames.lastIndex)) }
    fun setImageBlend(id: Long, mode: Int) = updateImage(id) { it.copy(blend = mode.coerceIn(0, blendNames.lastIndex)) }
    fun setOverlayMask(id: Long, mask: Int) = updateOverlay(id) { it.copy(mask = mask.coerceIn(0, 2)) }

    /** Chroma key panel opened: if the key is off, switch it on with the default green (removed at once, sliders keep their values). */
    fun ensureChromaDefault(id: Long) {
        com.clipverse.app.core.util.CrashReport.crumb("ensureChromaDefault")
        val o = _state.value.overlays.firstOrNull { it.id == id } ?: return
        if (!o.chroma) updateOverlay(id) { it.copy(chroma = true, chromaKey = 0, chromaC1 = 0, chromaC2 = 0, chromaC3 = 0) }
    }
    fun setOverlayChroma(id: Long, on: Boolean) = updateOverlay(id) { it.copy(chroma = on) }
    fun setOverlayChromaKey(id: Long, key: Int) = updateOverlay(id) { it.copy(chromaKey = key.coerceIn(0, 2)) }
    fun setOverlayChromaSim(id: Long, v: Float) = mutate("cksim$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(chromaSim = v.coerceIn(0f, 1f)) else it })
    }
    fun setOverlayChromaSmooth(id: Long, v: Float) = mutate("cksm$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(chromaSmooth = v.coerceIn(0f, 1f)) else it })
    }

    /** A colour picked on the picture: up to 3 are kept (the oldest drops out); picking turns the green screen on. */
    fun pickOverlayChroma(id: Long, argb: Int) = updateOverlay(id) { o ->
        when {
            o.chromaC1 == 0 -> o.copy(chroma = true, chromaC1 = argb)
            o.chromaC2 == 0 -> o.copy(chroma = true, chromaC2 = argb)
            o.chromaC3 == 0 -> o.copy(chroma = true, chromaC3 = argb)
            else -> o.copy(chroma = true, chromaC1 = o.chromaC2, chromaC2 = o.chromaC3, chromaC3 = argb)
        }
    }
    /** Version 22: the picker circle is dragged on the preview: this colour becomes THE key colour at once (chroma goes on). */
    fun setOverlayChromaPick(id: Long, argb: Int) = mutate("ckpick$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(chroma = true, chromaC1 = argb, chromaC2 = 0, chromaC3 = 0) else it })
    }
    fun clearOverlayChromaPicks(id: Long) = updateOverlay(id) { it.copy(chromaC1 = 0, chromaC2 = 0, chromaC3 = 0) }
    fun setOverlayChromaShadow(id: Long, v: Float) = mutate("ckshadow$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(chromaShadow = v.coerceIn(0f, 1f)) else it })
    }
    fun setOverlayChromaClean(id: Long, v: Float) = mutate("ckclean$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(chromaClean = v.coerceIn(0f, 1f)) else it })
    }
    fun resetOverlayChroma(id: Long) = updateOverlay(id) {
        it.copy(chroma = false, chromaKey = 0, chromaSim = 0.50f, chromaSmooth = 0.10f, chromaC1 = 0, chromaC2 = 0, chromaC3 = 0, chromaShadow = 0f, chromaClean = 0f)
    }

    fun setOverlayAnim(id: Long, animIn: Int?, animOut: Int?) = updateOverlay(id) {
        it.copy(animIn = animIn ?: it.animIn, animOut = animOut ?: it.animOut)
    }
    fun setOverlayAnimMs(id: Long, ms: Long) = mutate("anms$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(animMs = ms.coerceIn(200L, maxOf(200L, minOf(2000L, it.lengthMs / 2)))) else it })
    }

    /** Adds a keyframe at the playhead (with the look it has right now), or removes the one that is there. */
    fun toggleOverlayKeyframe(id: Long, atMs: Long) {
        val o = _state.value.overlays.firstOrNull { it.id == id } ?: return
        if (atMs < o.timelineStartMs || atMs > o.timelineEndMs) { toast("Move the playhead inside the video layer's bar"); return }
        val rel = (atMs - o.timelineStartMs).coerceIn(0L, o.lengthMs)
        val near = o.keyframes.firstOrNull { abs(it.tMs - rel) <= 120L }
        mutate { s ->
            s.copy(overlays = s.overlays.map { c ->
                if (c.id != id) c
                else if (near != null) {
                    val rest = c.keyframes - near
                    if (rest.isEmpty()) c.copy(                      // last one removed: keep its look as the fixed look
                        keyframes = emptyList(), x = near.x, y = near.y, scale = near.scale, rotation = near.rotation, opacity = near.opacity
                    ) else c.copy(keyframes = rest)
                } else {
                    val l = c.keyLook(atMs)
                    c.copy(keyframes = (c.keyframes + OverlayKeyframe(rel, l.x, l.y, l.scale, l.rotation, l.opacity)).sortedBy { it.tMs })
                }
            })
        }
        toast(if (near != null) "Keyframe removed" else "Keyframe added: move the playhead, then move or resize the video")
    }

    fun flipOverlay(id: Long) = updateOverlay(id) { it.copy(flipH = !it.flipH) }

    fun setOverlayVolume(id: Long, v: Float) = mutate("ovvol$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(volume = v.coerceIn(0f, 1f)) else it })
    }

    /** Fade in / out are limited to 3 s and to half of the bar each, so they never cross. */
    fun setOverlayFadeIn(id: Long, ms: Long) = mutate("ovfin$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(fadeInMs = ms.coerceIn(0L, minOf(3000L, it.lengthMs / 2))) else it })
    }

    fun setOverlayFadeOut(id: Long, ms: Long) = mutate("ovfout$id") { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(fadeOutMs = ms.coerceIn(0L, minOf(3000L, it.lengthMs / 2))) else it })
    }

    fun rotateOverlay90(id: Long) = updateOverlay(id) { o ->
        o.copy(rotation = (o.rotation + 90f) % 360f, keyframes = o.keyframes.map { it.copy(rotation = it.rotation + 90f) })
    }

    fun duplicateOverlay(id: Long) {
        val s0 = _state.value
        if (s0.overlays.size >= TimelineLayout.MaxOverlays) { toast("Up to ${TimelineLayout.MaxOverlays} video layers"); return }
        mutate { s ->
            val o = s.overlays.firstOrNull { it.id == id } ?: return@mutate s
            val copy = o.copy(id = ids.getAndIncrement(), x = (o.x + 0.06f).coerceAtMost(1f), y = (o.y + 0.06f).coerceAtMost(1f))
            s.copy(overlays = s.overlays + copy, selectedOverlayId = copy.id)
        }
    }

    /** Cuts the overlay video in two at the playhead (both parts stay on the timeline; max layers apply). */
    fun splitOverlay(id: Long, positionMs: Long) {
        com.clipverse.app.core.util.CrashReport.crumb("splitOverlay")
        val s0 = _state.value
        val o = s0.overlays.firstOrNull { it.id == id } ?: return
        if (positionMs < o.timelineStartMs + 300L || positionMs > o.timelineEndMs - 300L) { toast("Move the playhead inside the video layer's bar"); return }
        if (s0.overlays.size >= TimelineLayout.MaxOverlays) { toast("Up to ${TimelineLayout.MaxOverlays} video layers"); return }
        mutate { s ->
            val rel = positionMs - o.timelineStartMs
            val cut = o.startMs + (rel * o.speed).toLong()
            val l = o.keyLook(positionMs)
            val firstKf = when {
                o.keyframes.isEmpty() -> emptyList()
                else -> o.keyframes.filter { it.tMs <= rel }.ifEmpty { listOf(o.keyframes.first().copy(tMs = 0L)) }
            }
            val secondKf = if (o.keyframes.isEmpty()) emptyList() else
                listOf(OverlayKeyframe(0L, l.x, l.y, l.scale, l.rotation, l.opacity)) +
                    o.keyframes.filter { it.tMs > rel }.map { it.copy(tMs = it.tMs - rel) }
            val first = o.copy(endMs = cut, keyframes = firstKf, animOut = 0, fadeOutMs = 0L)
            val second = o.copy(
                id = ids.getAndIncrement(), startMs = cut, timelineStartMs = positionMs,
                keyframes = secondKf, animIn = 0, fadeInMs = 0L
            )
            s.copy(
                overlays = s.overlays.flatMap { if (it.id == id) listOf(first, second) else listOf(it) },
                selectedOverlayId = second.id
            )
        }
    }

    // --- gestures (call beginGesture() first)

    /** Moves the overlay bar on the timeline, keeping its length. */
    fun moveOverlay(id: Long, startMs: Long) = _state.update { s ->
        val o = s.overlays.firstOrNull { it.id == id } ?: return@update s
        val st = startMs.coerceIn(0L, maxOf(0L, s.totalMs - o.lengthMs))
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(timelineStartMs = st) else it })
    }

    /** Trims the overlay bar: new left edge and/or right edge, in timeline time. */
    fun resizeOverlay(id: Long, newStartMs: Long, newEndMs: Long) = _state.update { s ->
        val o = s.overlays.firstOrNull { it.id == id } ?: return@update s
        val head = newStartMs.coerceAtLeast(0L) - o.timelineStartMs
        val srcStart = (o.startMs + (head * o.speed).toLong()).coerceIn(0L, o.endMs - 300)
        val tlStart = o.timelineStartMs + ((srcStart - o.startMs) / o.speed).toLong()
        val maxLen = minOf(((o.sourceDurationMs - srcStart) / o.speed).toLong(), maxOf(300L, s.totalMs - tlStart))   // timeline ms
        val len = (newEndMs - tlStart).coerceIn(300L, maxOf(300L, maxLen))
        s.copy(overlays = s.overlays.map { if (it.id == id) it.copy(timelineStartMs = tlStart, startMs = srcStart, endMs = srcStart + (len * o.speed).toLong()) else it })
    }

    /** Finger drag / pinch on the preview: dx, dy are fractions of the frame, zoom is a multiplier. */
    fun transformOverlay(id: Long, dx: Float, dy: Float, zoom: Float, turn: Float = 0f, atMs: Long = 0L) = _state.update { s ->
        s.copy(overlays = s.overlays.map {
            if (it.id != id) it else it.withEdit(atMs) { l ->
                l.copy(
                    x = (l.x + dx).coerceIn(0f, 1f), y = (l.y + dy).coerceIn(0f, 1f),
                    scale = (l.scale * zoom).coerceIn(0.1f, 4f),
                    rotation = ((l.rotation + turn) % 360f + 360f) % 360f      // two-finger twist
                )
            }
        })
    }

    /** Corner handle drag: change the width by [dScale] (fraction of the frame width). */
    fun resizeOverlayScale(id: Long, dScale: Float, atMs: Long = 0L) = _state.update { s ->
        s.copy(overlays = s.overlays.map { if (it.id == id) it.withEdit(atMs) { l -> l.copy(scale = (l.scale + dScale).coerceIn(0.1f, 4f)) } else it })
    }

    // ------------------------------------------------------------ audio / music library

    fun refreshLibrary() {
        viewModelScope.launch {
            _library.value = withContext(Dispatchers.IO) { MusicLibrary.list(getApplication()) }
        }
    }

    /** Free: one music track. Pro: up to [MAX_TRACKS] tracks that play together. */
    fun useTrack(track: LibraryTrack) {
        val s = _state.value
        val count = (if (s.audio != null) 1 else 0) + s.extraAudios.size
        if (s.audio != null) {
            if (!com.clipverse.app.core.pro.ProAccess.isPaidPro) { toast("More than one music track is a Pro feature"); return }
            if (count >= MAX_TRACKS) { toast("You can add up to $MAX_TRACKS music tracks"); return }
        }
        mutate {
            val item = AudioItem(ids.getAndIncrement(), track.file.toUri(), track.name, track.durationMs)
            if (it.audio == null) it.copy(audio = item)
            else it.copy(extraAudios = it.extraAudios + item, selectedExtraId = item.id, selectedAudio = true,
                selectedClipId = null, selectedTextId = null, selectedOverlayId = null, selectedImageId = null)
        }
    }

    /** "Replace" in the music toolbar: swaps the selected bar's sound, keeping its place and volume. */
    fun replaceSelectedTrack(track: LibraryTrack) = mutate { s ->
        val fresh = AudioItem(ids.getAndIncrement(), track.file.toUri(), track.name, track.durationMs)
        val ex = s.selectedExtraId
        if (ex != null) s.copy(extraAudios = s.extraAudios.map { if (it.id == ex) fresh.copy(startMs = it.startMs, volume = it.volume) else it }, selectedExtraId = fresh.id)
        else s.copy(audio = s.audio?.let { fresh.copy(startMs = it.startMs, volume = it.volume) } ?: fresh)
    }

    /** Applies [f] to the selected music bar (track 1 or an extra one). */
    private fun EditorState.mapSelectedTrack(f: (AudioItem) -> AudioItem): EditorState {
        val ex = selectedExtraId
        return if (ex != null) copy(extraAudios = extraAudios.map { if (it.id == ex) f(it) else it })
        else copy(audio = audio?.let(f))
    }

    /** Deletes the selected bar when [id] is null, else track 1 (id = 0) or the extra track with that id. */
    fun removeAudio() = mutate { it.removeTrack(if (it.selectedAudio) (it.selectedExtraId ?: 0L) else 0L) }
    fun removeTrack(id: Long) = mutate { it.removeTrack(id) }
    private fun EditorState.removeTrack(id: Long): EditorState =
        if (id == 0L) {
            // removing track 1 promotes the first extra track to track 1
            val next = extraAudios.firstOrNull()
            copy(audio = next, extraAudios = extraAudios.drop(1), selectedExtraId = null, selectedAudio = false)
        } else copy(extraAudios = extraAudios.filterNot { it.id == id }, selectedExtraId = null, selectedAudio = false)

    fun selectAudio(on: Boolean) = _state.update {
        if (on && it.audio != null) it.copy(selectedAudio = true, selectedExtraId = null, selectedClipId = null, selectedTextId = null, selectedOverlayId = null, selectedImageId = null)
        else it.copy(selectedAudio = false, selectedExtraId = null)
    }

    fun selectExtraTrack(id: Long) = _state.update {
        if (it.selectedAudio && it.selectedExtraId == id) it.copy(selectedAudio = false, selectedExtraId = null)
        else it.copy(selectedAudio = true, selectedExtraId = id, selectedClipId = null, selectedTextId = null, selectedOverlayId = null, selectedImageId = null)
    }

    /** The full length of a sound file, read once in the background: its bar can then be pulled longer again. */
    private val soundLength = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun readSoundLength(uri: Uri) {
        val k = uri.toString()
        if (soundLength.containsKey(k)) return
        viewModelScope.launch(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(getApplication<Application>(), uri)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { soundLength[k] = it }
            } catch (_: Exception) {
            } finally { runCatching { r.release() } }
        }
    }

    /** Pulls an edge of a music bar (timeline ms). [id] 0 = the first track, else an extra track. */
    fun resizeSound(id: Long, newStartMs: Long, newEndMs: Long) = _state.update { s ->
        fun f(a: AudioItem): AudioItem {
            val head = (newStartMs.coerceAtLeast(0L) - a.startMs).coerceIn(-minOf(a.inMs, a.startMs), maxOf(0L, a.durationMs - 300L))
            val start = a.startMs + head
            val inMs = a.inMs + head
            val most = maxOf(300L, (soundLength[a.uri.toString()] ?: (a.inMs + a.durationMs)) - inMs)
            return a.copy(startMs = start, inMs = inMs, durationMs = (newEndMs - start).coerceIn(300L, most))
        }
        if (id == 0L) s.copy(audio = s.audio?.let { f(it) }) else s.copy(extraAudios = s.extraAudios.map { if (it.id == id) f(it) else it })
    }

    /** Chooses a music bar (0 = the first track) and learns how long its file is. */
    fun chooseSound(id: Long) {
        _state.update {
            it.copy(selectedAudio = true, selectedExtraId = id.takeIf { x -> x != 0L }, selectedClipId = null, selectedTextId = null, selectedOverlayId = null, selectedImageId = null)
        }
        _state.value.selectedTrack?.let { readSoundLength(it.uri) }
    }

    fun moveExtraTrack(id: Long, startMs: Long) = _state.update { s ->
        s.copy(extraAudios = s.extraAudios.map { if (it.id == id) it.copy(startMs = startMs.coerceIn(0L, maxOf(0L, s.totalMs - 300))) else it })
    }

    /** Cover frame (timeline ms), clamped to the video length. One undo step. */
    fun setCover(ms: Long) = mutate { it.copy(coverMs = ms.coerceIn(0L, it.totalMs)) }

    /** Music fade in / out (ms). One undo step. Together they never exceed half of the bar. */
    fun setAudioFade(fadeInMs: Long, fadeOutMs: Long) = mutate { s ->
        val a = s.selectedTrack ?: return@mutate s
        val cap = a.barLengthMs(s.totalMs) / 2
        val fi = fadeInMs.coerceIn(0L, cap)
        val fo = fadeOutMs.coerceIn(0L, (cap - fi).coerceAtLeast(0L))
        s.mapSelectedTrack { it.copy(fadeInMs = fi, fadeOutMs = fo) }
    }

    fun setAudioVolume(v: Float) = mutate { s -> s.mapSelectedTrack { it.copy(volume = v.coerceIn(0f, 1f)) } }

    /** Cuts the music at the playhead: [keepAfter] = true removes the part before it, false removes the part after it. */
    fun cutAudio(positionMs: Long, keepAfter: Boolean) {
        val a = _state.value.selectedTrack ?: return
        val rel = positionMs - a.startMs
        if (rel < 300L || rel > a.durationMs - 300L) { toast("Move the playhead inside the music bar"); return }
        mutate { s ->
            s.mapSelectedTrack { if (keepAfter) it.copy(startMs = positionMs, inMs = it.inMs + rel, durationMs = it.durationMs - rel) else it.copy(durationMs = rel) }
        }
    }

    /** Music that was chosen before the editor opened ("Use this sound"): the video's own sound is turned off. */
    fun setStartMusic(file: File, name: String, muteVideo: Boolean) {
        viewModelScope.launch {
            var tries = 0
            while (_state.value.clips.isEmpty() && tries < 50) { delay(100); tries++ }
            val dur = withContext(Dispatchers.IO) { MusicLibrary.durationOf(file) }
            mutate { s ->
                s.copy(
                    audio = AudioItem(ids.getAndIncrement(), file.toUri(), name, dur),
                    clips = if (muteVideo) s.clips.map { it.copy(volume = 0f) } else s.clips
                )
            }
        }
    }

    fun setVoice(file: File) {
        viewModelScope.launch {
            val dur = withContext(Dispatchers.IO) { MusicLibrary.durationOf(file) }
            mutate { it.copy(voice = AudioItem(ids.getAndIncrement(), file.toUri(), "Voice-over", dur)) }
        }
    }

    fun removeVoice() = mutate { it.copy(voice = null) }

    /** Text animation (in / out / loop + length) for one text or sticker. One undo step. */
    fun setTextAnim(id: Long, animIn: Int, animOut: Int, animLoop: Int, ms: Long) = mutate { s ->
        s.copy(texts = s.texts.map { if (it.id == id) it.copy(animIn = animIn, animOut = animOut, animLoop = animLoop, animMs = ms) else it })
    }

    private var ttsBusy = false

    /**
     * Text to speech with the phone's own engine (free, works offline): speaks [text] into a wav file and adds it as the
     * voice-over. [voiceKind] 0 normal, 1 deep, 2 high; [rate] speech speed (1 = normal). Urdu needs the Urdu voice installed.
     */
    fun textToSpeech(text: String, localeTag: String, voiceKind: Int, rate: Float) {
        val t = text.trim()
        if (t.isEmpty()) { toast("Type some text first"); return }
        if (ttsBusy) return
        ttsBusy = true
        toast("Creating the voice...")
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val out = File(File(app.cacheDir, "tts").apply { mkdirs() }, "tts_${System.currentTimeMillis()}.wav")
                val err = kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
                    var engine: android.speech.tts.TextToSpeech? = null
                    engine = android.speech.tts.TextToSpeech(app) { status ->
                        val e = engine
                        if (status != android.speech.tts.TextToSpeech.SUCCESS || e == null) {
                            if (cont.isActive) cont.resume("The phone's text-to-speech engine is not available.", null); return@TextToSpeech
                        }
                        val loc = java.util.Locale.forLanguageTag(localeTag)
                        val avail = e.isLanguageAvailable(loc)
                        if (avail < android.speech.tts.TextToSpeech.LANG_AVAILABLE) {
                            e.shutdown()
                            if (cont.isActive) cont.resume("This voice (${loc.displayLanguage}) is not installed on this phone. Install it in Settings > Text-to-speech.", null); return@TextToSpeech
                        }
                        e.language = loc
                        e.setPitch(when (voiceKind) { 1 -> 0.75f; 2 -> 1.3f; else -> 1f })
                        e.setSpeechRate(rate.coerceIn(0.5f, 1.8f))
                        e.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) { e.shutdown(); if (cont.isActive) cont.resume(null, null) }
                            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { e.shutdown(); if (cont.isActive) cont.resume("The voice could not be created.", null) }
                        })
                        val r = e.synthesizeToFile(t, null, out, "clipverse_tts")
                        if (r != android.speech.tts.TextToSpeech.SUCCESS) { e.shutdown(); if (cont.isActive) cont.resume("The voice could not be created.", null) }
                    }
                    cont.invokeOnCancellation { try { engine?.shutdown() } catch (_: Exception) {} }
                }
                if (err != null) { toast(err); return@launch }
                if (!out.exists() || out.length() < 200L) { toast("The voice could not be created."); return@launch }
                setVoice(out)
                toast("Voice added")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("The voice could not be created.")
            } finally {
                ttsBusy = false
            }
        }
    }

    /** Copy a music file picked from the device into the Music Library. */
    fun importAudio(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = app.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (c.moveToFirst() && col >= 0) c.getString(col) else null
                    } ?: "Music_${System.currentTimeMillis()}.mp3"
                    val out = File(MusicLibrary.dir(app), name)
                    app.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { i.copyTo(it) } }
                }.isSuccess
            }
            toast(if (ok) "Added to the Music Library" else "The audio could not be added")
            refreshLibrary()
        }
    }

    /** Gallery video -> its audio -> Music Library. */
    /** Overlay video -> its sound becomes a music track (starting where the layer starts) and the layer is muted. Also saved in the Music Library. */
    fun extractOverlayAudio(id: Long) {
        val o = _state.value.overlays.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            toast("Extracting audio...")
            val file = try { exporter.extractAudio(o.uri) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (file == null || !file.exists() || file.length() < 200L) { toast("This video has no sound to extract"); return@launch }
            refreshLibrary()
            val dur = withContext(Dispatchers.IO) { MusicLibrary.durationOf(file) }
            val s = _state.value
            val full = s.audio != null && (!com.clipverse.app.core.pro.ProAccess.isPaidPro || s.extraAudios.size + 1 >= MAX_TRACKS)
            if (full) { toast("Audio saved to the Music Library (add it from there)"); return@launch }
            mutate { st ->
                val item = AudioItem(
                    ids.getAndIncrement(), file.toUri(), "Audio from video",
                    durationMs = (o.endMs - o.startMs).coerceAtMost(dur).coerceAtLeast(300L),
                    startMs = o.timelineStartMs.coerceAtLeast(0L), inMs = o.startMs.coerceAtMost((dur - 300L).coerceAtLeast(0L))
                )
                val muted = st.overlays.map { if (it.id == id) it.copy(volume = 0f) else it }
                if (st.audio == null) st.copy(audio = item, overlays = muted) else st.copy(extraAudios = st.extraAudios + item, overlays = muted)
            }
            toast("Audio extracted: it is now a music track")
        }
    }

    /** Adds a built-in sound effect as an audio track at the playhead. */
    fun addSoundFx(index: Int, positionMs: Long) {
        val s = _state.value
        if (s.clips.isEmpty()) { toast("Add a video first"); return }
        if (s.audio != null && (!com.clipverse.app.core.pro.ProAccess.isPaidPro || s.extraAudios.size + 1 >= MAX_TRACKS)) {
            toast("No free audio track. Remove one first."); return
        }
        viewModelScope.launch {
            val file = try {
                withContext(Dispatchers.IO) {
                    val dir = File(getApplication<Application>().filesDir, "sfx").apply { mkdirs() }
                    File(dir, "sfx_$index.wav").also { SoundFx.write(index, it) }
                }
            } catch (e: java.io.IOException) { toast("Could not create the sound"); return@launch }
            mutate { st ->
                val item = AudioItem(ids.getAndIncrement(), file.toUri(), SoundFx.names[index],
                    durationMs = SoundFx.durationMs(index), startMs = positionMs.coerceAtLeast(0L))
                if (st.audio == null) st.copy(audio = item) else st.copy(extraAudios = st.extraAudios + item)
            }
        }
    }

    private var speechBusy = false

    /**
     * Text to speech (CapCut style screen): speaks [text] with voice card [voiceIndex] into a wav file and adds it as its OWN
     * audio track at [atMs] (a normal bar: select, move, cut, volume, fade, delete). It is never joined to a text clip,
     * so text and voice always keep separate lengths. [onResult] gets true when the track was added.
     * Track rule is the same as for sound effects: free = one audio track, Pro = up to [MAX_TRACKS].
     */
    fun addSpeechTrack(text: String, localeTag: String, voiceIndex: Int, atMs: Long, onResult: (Boolean) -> Unit) {
        val t = text.trim()
        val s0 = _state.value
        if (t.isEmpty()) { toast("Type some text first"); onResult(false); return }
        if (s0.clips.isEmpty()) { toast("Add a video first"); onResult(false); return }
        if (s0.audio != null && (!com.clipverse.app.core.pro.ProAccess.isPaidPro || s0.extraAudios.size + 1 >= MAX_TRACKS)) {
            toast("No free audio track. Remove one first."); onResult(false); return
        }
        if (speechBusy) return
        speechBusy = true
        val voice = TtsVoices[voiceIndex.coerceIn(0, TtsVoices.size - 1)]
        viewModelScope.launch {
            var ok = false
            try {
                val app = getApplication<Application>()
                val dir = File(app.filesDir, "tts").apply { mkdirs() }
                // Dream / Adam / Liam = AI voices from the ClipVerse server (login, 500 characters a day). If the server says no
                // (daily limit, not logged in, no internet ...), the same text is made with the phone's own voice instead.
                val elevenId = voice.elevenId
                var out = File(dir, "tts_${System.currentTimeMillis()}." + (if (elevenId != null) "mp3" else "wav"))
                var err: String? = null
                var usePhone = elevenId == null
                var aiLeft = -1
                if (elevenId != null) {
                    when (val r = com.clipverse.app.core.util.ElevenLabsApi.speak(elevenId, t, localeTag, out)) {
                        is com.clipverse.app.core.util.ElevenLabsApi.Result.Ok -> aiLeft = r.remaining
                        com.clipverse.app.core.util.ElevenLabsApi.Result.Limit -> { toast("Daily limit reached (500 characters). Using the phone voice."); usePhone = true }
                        com.clipverse.app.core.util.ElevenLabsApi.Result.NoLogin -> { com.clipverse.app.feature.join.JoinDoor.needed(); toast("The AI voices need an account. Using the phone voice."); usePhone = true }
                        is com.clipverse.app.core.util.ElevenLabsApi.Result.Fail -> { toast(r.message + " Using the phone voice."); usePhone = true }
                    }
                    if (usePhone) { out.delete(); out = File(dir, "tts_${System.currentTimeMillis()}.wav") }
                }
                if (usePhone) err = TtsEngineUtil.synthesize(app, t, localeTag, voice, voiceIndex, out)
                if (err != null) { out.delete(); toast(err); return@launch }
                val dur = withContext(Dispatchers.IO) { MusicLibrary.durationOf(out) }
                if (!out.exists() || out.length() < 200L || dur < 100L) { out.delete(); toast("The voice could not be created."); return@launch }
                val label = "TTS: " + t.replace('\n', ' ').take(22)
                mutate { st ->
                    val item = AudioItem(
                        ids.getAndIncrement(), out.toUri(), label, dur,
                        startMs = atMs.coerceIn(0L, maxOf(0L, st.totalMs - 300L)), waveform = true
                    )
                    if (st.audio == null) st.copy(
                        audio = item, selectedExtraId = null, selectedAudio = true,
                        selectedClipId = null, selectedTextId = null, selectedOverlayId = null, selectedImageId = null
                    ) else st.copy(
                        extraAudios = st.extraAudios + item, selectedExtraId = item.id, selectedAudio = true,
                        selectedClipId = null, selectedTextId = null, selectedOverlayId = null, selectedImageId = null
                    )
                }
                toast(if (!usePhone && aiLeft >= 0) "AI voice added. $aiLeft characters left today." else "Voice added to the timeline")
                ok = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("The voice could not be created.")
            } finally {
                speechBusy = false
                onResult(ok)
            }
        }
    }

    fun extractAudio(videoUri: Uri) {
        viewModelScope.launch {
            toast("Extracting audio...")
            try {
                exporter.extractAudio(videoUri)
                toast("Audio saved to the Music Library")
            } catch (e: Exception) {
                toast("The audio could not be extracted (the video may have no sound)")
            }
            refreshLibrary()
        }
    }
}

/**
 * Changes the look of an overlay. Without keyframes it edits the fixed x / y / scale / rotation / opacity.
 * With keyframes it writes a keyframe at the playhead (replacing one that is within 60 ms), like CapCut.
 */
private fun OverlayClip.withEdit(atMs: Long, f: (OverlayLook) -> OverlayLook): OverlayClip {
    if (keyframes.isEmpty()) {
        val l = f(OverlayLook(x, y, scale, rotation, opacity))
        return copy(x = l.x, y = l.y, scale = l.scale, rotation = l.rotation, opacity = l.opacity)
    }
    val rel = (atMs - timelineStartMs).coerceIn(0L, lengthMs)
    val n = f(keyLook(atMs))
    val kf = OverlayKeyframe(rel, n.x, n.y, n.scale, n.rotation, n.opacity)
    return copy(keyframes = (keyframes.filterNot { abs(it.tMs - rel) <= 60L } + kf).sortedBy { it.tMs })
}
