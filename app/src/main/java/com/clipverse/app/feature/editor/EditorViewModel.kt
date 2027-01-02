package com.clipverse.app.feature.editor

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.data.model.SoundRef
import com.clipverse.app.feature.sounds.SoundHub
import com.clipverse.app.feature.sounds.label
import com.clipverse.app.feature.upload.UploadRequest
import com.clipverse.app.feature.upload.VideoPrep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Stage { PICK, EDIT, DETAILS }

enum class Tool(val label: String) {
    TRIM("Trim"), SPLIT("Split"), FILTER("Filters"), TEXT("Text"), STICKER("Stickers"), MUSIC("Music"),
    VOICE("Voice"), SPEED("Speed"), ROTATE("Rotate"), CROP("Crop"), COVER("Cover")
}

/** Everything about the Editor: the project, the selected tool, the flow Pick -> Edit -> Details, and the draft. */
class EditorViewModel(app: Application) : AndroidViewModel(app) {
    var stage by mutableStateOf(Stage.PICK)
        private set
    var project by mutableStateOf<EditProject?>(null)
        private set
    /** "+" quick upload: a picked video goes straight to the post screen (the editor only opens when asked). */
    var quick by mutableStateOf(false)
    /** The editor was opened from the post screen ("Edit"): back returns there instead of throwing the video away. */
    var editFromDetails by mutableStateOf(false)
    /** Set when a saved project (Edit home > Projects) is open in the editor. */
    var editingProjectId by mutableStateOf<String?>(null)

    /** Opens a saved project of the Pro editor. */
    fun openSaved(id: String, videoPath: String, durationMs: Long, width: Int, height: Int) {
        val d = durationMs.coerceAtLeast(1000L)
        project = EditProject(
            videoPath = videoPath, durationMs = d, srcWidth = width, srcHeight = height,
            segments = listOf(Segment(0L, d)), coverMs = minOf(1_000L, d / 2), type = if (height >= width) "short" else "long"
        )
        editingProjectId = id
        stage = Stage.EDIT
    }
    var tool by mutableStateOf(Tool.TRIM)
    var selectedSegment by mutableIntStateOf(0)
    var selectedItem by mutableStateOf<Long?>(null)
    var busy by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var hasDraft by mutableStateOf(false)
        private set
    var soundBusy by mutableStateOf(false)
        private set
    var soundError by mutableStateOf<String?>(null)
        private set
    /** 0..100 while a Duet is being made, -1 otherwise */
    var duetProgress by mutableIntStateOf(-1)
        private set

    /** Playhead as a position of the SOURCE video (ms). The screen writes it, the timeline reads it. */
    var playheadMs by mutableLongStateOf(0L)

    private var saveJob: Job? = null

    init {
        refreshDraft()
    }

    /** The new Pro editor does not keep drafts, so there is never an old draft to continue. */
    fun refreshDraft() {
        hasDraft = false
    }

    // ---------------------------------------------------------------- start / finish

    fun pick(uri: Uri) {
        if (busy) return
        editingProjectId = null
        loadError = null
        dropSound()
        busy = true
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                withContext(Dispatchers.IO) { EditorFiles.clear(ctx) }
                // a photo is first turned into a short silent video clip
                val photo = com.clipverse.app.feature.proeditor.ImageToVideo.isImage(ctx, uri)
                val srcUri = if (photo) (com.clipverse.app.feature.proeditor.ImageToVideo.make(ctx, uri)
                    ?: throw IllegalStateException("photo")) else uri
                com.clipverse.app.core.pro.PendingExtras.firstIsPhoto = photo
                val film = if (photo || quick) null else withContext(Dispatchers.IO) { EditorFiles.refer(ctx, srcUri) }
                if (film == null && withContext(Dispatchers.IO) { EditorFiles.sizeOf(ctx, srcUri) > ctx.filesDir.usableSpace - 200_000_000L }) {
                    loadError = "There is not enough free space on your phone for this video."; busy = false; return@launch
                }
                val file = film ?: EditorFiles.copyIn(ctx, srcUri, "video_${System.currentTimeMillis()}.mp4")
                val info = withContext(Dispatchers.IO) { VideoPrep.readInfo(ctx, EditorFiles.uriOf(file)) }
                if (info == null) {
                    file.delete()
                    loadError = "This video could not be opened. Please choose another one."
                } else {
                    project = EditProject(
                        videoPath = file.absolutePath,
                        durationMs = info.durationMs,
                        srcWidth = info.width,
                        srcHeight = info.height,
                        segments = listOf(Segment(0L, minOf(info.durationMs, LONG_MAX_MS))),
                        coverMs = minOf(1_000L, info.durationMs / 2),
                        type = if (info.portrait) "short" else "long"
                    )
                    selectedSegment = 0
                    selectedItem = null
                    playheadMs = 0L
                    tool = Tool.TRIM
                    // quick upload: one plain video -> post screen (also with a sound: it is added there); several clips or a photo still need the editor
                    val needsEditor = photo || com.clipverse.app.core.pro.PendingExtras.uris.isNotEmpty()
                    editFromDetails = false
                    stage = if (quick && !needsEditor) Stage.DETAILS else Stage.EDIT
                    saveNow()
                    // "Use this sound" was chosen on a Short: put that sound on this new video
                    SoundHub.pending?.let {
                        SoundHub.pending = null
                        useSound(it)
                    }
                }
            } catch (e: Exception) {
                loadError = "This video could not be opened. Please choose another one."
            }
            busy = false
        }
    }

    /** Duet: the original (downloaded) and the person's own video side by side, then on to the editor. */
    fun startDuet(uri: Uri) {
        val d = SoundHub.duet ?: return
        if (busy) return
        loadError = null
        busy = true
        duetProgress = 0
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            withContext(Dispatchers.IO) { EditorFiles.clear(ctx) }
            val orig = EditorFiles.newFile(ctx, "orig", "mp4")
            val mineFile = File(EditorFiles.dir(ctx), "mine_${System.currentTimeMillis()}.mp4")
            try {
                SoundHub.download(d.url, orig)
                val mine = EditorFiles.copyIn(ctx, uri, mineFile.name)
                val oInfo = withContext(Dispatchers.IO) { VideoPrep.readInfo(ctx, Uri.fromFile(orig)) }
                val mInfo = withContext(Dispatchers.IO) { VideoPrep.readInfo(ctx, Uri.fromFile(mine)) }
                if (oInfo == null || mInfo == null) throw com.clipverse.app.core.util.UploadException("One of the videos could not be opened.")
                val out = EditorFiles.newFile(ctx, "video", "mp4")
                DuetExporter.export(ctx, orig, oInfo, mine, mInfo, SHORT_MAX_MS, out) { duetProgress = it }
                val info = withContext(Dispatchers.IO) { VideoPrep.readInfo(ctx, Uri.fromFile(out)) }
                    ?: throw com.clipverse.app.core.util.UploadException("The Duet could not be opened.")
                project = EditProject(
                    videoPath = out.absolutePath,
                    durationMs = info.durationMs,
                    srcWidth = info.width,
                    srcHeight = info.height,
                    segments = listOf(Segment(0L, minOf(info.durationMs, LONG_MAX_MS))),
                    coverMs = minOf(1_000L, info.durationMs / 2),
                    type = "short",
                    caption = "🎭 Duet with @" + d.name + " #duet #ClipVerse"
                )
                SoundHub.duet = null
                selectedSegment = 0
                selectedItem = null
                playheadMs = 0L
                tool = Tool.TRIM
                stage = Stage.EDIT
                saveNow()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: com.clipverse.app.core.util.UploadException) {
                loadError = e.message
            } catch (e: Exception) {
                loadError = "The Duet could not be made. Please try another video."
            } finally {
                try { orig.delete() } catch (e: Exception) { }
                try { mineFile.delete() } catch (e: Exception) { }
                duetProgress = -1
                busy = false
            }
        }
    }

    /**
     * The chosen sound becomes the music of the project, from the chosen part on. The sound of the video itself is off when the song was
     * already playing while it was filmed, and for the sound of somebody's video (like the website); next to a song voices stay to be heard.
     */
    fun useSound(s: SoundRef) {
        if (project == null) return
        soundJob?.cancel()
        soundBusy = true
        soundError = null
        lastSound = s
        soundJob = viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val f = com.clipverse.app.feature.sounds.SoundFiles.part(ctx, com.clipverse.app.feature.sounds.SoundFiles.get(ctx, s), s.startMs, LONG_MAX_MS + 1_000L, EditorFiles.newFile(ctx, "music", "m4a"))
                val old = project?.musicPath
                val own = s.url.startsWith("file:")                                       // a song from the phone: nobody else can use it from this video
                val song = own || com.clipverse.app.feature.sounds.isSafeSoundId(s.id)
                change {
                    it.copy(
                        musicPath = f.absolutePath,
                        musicName = s.label,
                        videoVolume = if (s.sung || !song) 0f else if (it.videoVolume == 0f) 1f else it.videoVolume,
                        musicVolume = 1f,
                        soundId = if (own) "" else s.id,
                        soundUrl = if (own) "" else s.url,
                        soundBy = if (own) "" else s.by
                    )
                }
                if (old != null && old != f.absolutePath) File(old).delete()
                lastSound = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: com.clipverse.app.core.util.UploadException) {
                soundError = e.message
            } catch (e: Exception) {
                soundError = "The sound could not be added. Check your internet and try again."
            }
            soundBusy = false
        }
    }
    private var soundJob: kotlinx.coroutines.Job? = null
    private var lastSound: SoundRef? = null
    fun soundAgain() { lastSound?.let { useSound(it) } }
    /** the video is posted without the sound that could not be added */
    fun soundGiveUp() { lastSound = null; soundError = null }
    private fun dropSound() { soundJob?.cancel(); soundJob = null; lastSound = null; soundBusy = false; soundError = null }

    fun continueDraft() {
        viewModelScope.launch {
            val p = withContext(Dispatchers.IO) { EditorFiles.loadDraft(getApplication()) }
            if (p == null) {
                hasDraft = false
                loadError = "The draft could not be opened."
            } else {
                project = p
                selectedSegment = 0
                selectedItem = null
                playheadMs = p.segments.firstOrNull()?.startMs ?: 0L
                tool = Tool.TRIM
                stage = Stage.EDIT
            }
        }
    }

    fun discardDraft() {
        dropSound()
        EditorFiles.clear(getApplication())
        editingProjectId = null
        editFromDetails = false
        project = null
        hasDraft = false
        stage = Stage.PICK
    }

    /** Leave the editor but keep the draft (shown as "Continue editing" on the first screen). */
    fun exitKeepDraft() {
        saveNow()
        project = null
        stage = Stage.PICK
        refreshDraft()
    }

    /** After a successful upload. */
    fun finished() {
        project = null
        hasDraft = false
        stage = Stage.PICK
    }

    /** The new Pro editor exported a finished video: it becomes a plain project and we go to the details step. */
    fun useExported(file: File, chosenCoverMs: Long = -1L) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = withContext(Dispatchers.IO) { VideoPrep.readInfo(ctx, Uri.fromFile(file)) }
            if (info == null) {
                loadError = "The exported video could not be opened."
                return@launch
            }
            val old = project
            val safe = SoundHub.exportSound
            SoundHub.exportSound = null
            val p = EditProject(
                videoPath = file.absolutePath,
                durationMs = info.durationMs,
                srcWidth = info.width,
                srcHeight = info.height,
                segments = listOf(Segment(0L, info.durationMs)),
                // the cover chosen in the Pro editor (the exported video has the same timeline), else the old default
                coverMs = if (chosenCoverMs >= 0L) chosenCoverMs.coerceIn(0L, info.durationMs) else minOf(1_000L, info.durationMs / 2),
                type = if (info.portrait) "short" else "long",
                caption = old?.caption.orEmpty(),
                soundId = safe?.id ?: old?.soundId.orEmpty(),
                soundUrl = safe?.url ?: old?.soundUrl.orEmpty(),
                soundBy = safe?.by ?: old?.soundBy.orEmpty()
            )
            project = p
            selectedSegment = 0
            selectedItem = null
            withContext(Dispatchers.IO) { EditorFiles.prune(ctx, p) }
            stage = Stage.DETAILS
        }
    }

    fun goDetails() {
        selectedItem = null
        saveNow()
        stage = Stage.DETAILS
    }

    fun backToEdit() {
        saveNow()
        stage = Stage.EDIT
    }

    /** Post screen "Edit": open the Pro editor on this video; its back button comes back here. */
    fun editFromPost() {
        editFromDetails = true
        saveNow()
        stage = Stage.EDIT
    }

    // ---------------------------------------------------------------- draft

    private fun change(block: (EditProject) -> EditProject) {
        val p = project ?: return
        project = block(p)
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(600)
            saveNow()
        }
    }

    fun saveNow() {
        val p = project ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { EditorFiles.saveDraft(ctx, p) }
    }

    // ---------------------------------------------------------------- trim / split / delete

    fun selectSegmentAt(ms: Long) {
        val p = project ?: return
        val i = p.segments.indexOfFirst { ms >= it.startMs && ms <= it.endMs }
        if (i >= 0) selectedSegment = i
    }

    fun setSegmentStart(i: Int, ms: Long) = change { p ->
        val s = p.segments.getOrNull(i) ?: return@change p
        val min = p.segments.getOrNull(i - 1)?.endMs ?: 0L
        val v = ms.coerceIn(min, s.endMs - MIN_PART_MS)
        p.copy(segments = p.segments.toMutableList().also { it[i] = s.copy(startMs = v) })
    }

    fun setSegmentEnd(i: Int, ms: Long) = change { p ->
        val s = p.segments.getOrNull(i) ?: return@change p
        val max = p.segments.getOrNull(i + 1)?.startMs ?: p.durationMs
        val v = ms.coerceIn(s.startMs + MIN_PART_MS, max)
        p.copy(segments = p.segments.toMutableList().also { it[i] = s.copy(endMs = v) })
    }

    /** Splits the part under the playhead into two parts. Returns false when the playhead is too close to an edge. */
    fun split(atMs: Long): Boolean {
        val p = project ?: return false
        val i = p.segments.indexOfFirst { atMs >= it.startMs + MIN_PART_MS && atMs <= it.endMs - MIN_PART_MS }
        if (i < 0) return false
        val s = p.segments[i]
        val list = p.segments.toMutableList()
        list[i] = Segment(s.startMs, atMs)
        list.add(i + 1, Segment(atMs, s.endMs))
        change { it.copy(segments = list) }
        selectedSegment = i + 1
        return true
    }

    fun canDeleteSegment(): Boolean = (project?.segments?.size ?: 0) > 1

    fun deleteSegment() {
        val p = project ?: return
        if (p.segments.size < 2) return
        val i = selectedSegment.coerceIn(0, p.segments.lastIndex)
        val list = p.segments.toMutableList().also { it.removeAt(i) }
        change { it.copy(segments = list) }
        selectedSegment = i.coerceAtMost(list.lastIndex)
        playheadMs = list[selectedSegment].startMs
    }

    // ---------------------------------------------------------------- look

    fun setFilter(id: String) = change { it.copy(filterId = id) }
    fun setSpeed(v: Float) = change { it.copy(speed = v) }
    fun rotate() = change { it.copy(rotation = (it.rotation + 90) % 360) }
    fun setCrop(c: String) = change { it.copy(crop = c) }
    fun setCover(sourceMs: Long) = change { it.copy(coverMs = sourceMs.coerceIn(0L, it.durationMs)) }

    // ---------------------------------------------------------------- text / sticker

    fun addText(text: String, color: Int) {
        val t = text.trim().take(80)
        if (t.isEmpty()) return
        val p = project ?: return
        val id = p.nextId
        change { it.copy(texts = it.texts + TextItem(id, t, color, 0.06f, 0.5f, 0.5f), nextId = id + 1) }
        selectedItem = id
    }

    fun addSticker(emoji: String) {
        val p = project ?: return
        val id = p.nextId
        change { it.copy(stickers = it.stickers + StickerItem(id, emoji, 0.14f, 0.5f, 0.5f), nextId = id + 1) }
        selectedItem = id
    }

    fun editText(id: Long, text: String? = null, color: Int? = null) = change { p ->
        p.copy(texts = p.texts.map {
            if (it.id != id) it else it.copy(text = text?.take(80) ?: it.text, color = color ?: it.color)
        })
    }

    fun moveItem(id: Long, dx: Float, dy: Float) = change { p ->
        p.copy(
            texts = p.texts.map { if (it.id == id) it.copy(x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f)) else it },
            stickers = p.stickers.map { if (it.id == id) it.copy(x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f)) else it }
        )
    }

    fun setItemSize(id: Long, size: Float) = change { p ->
        p.copy(
            texts = p.texts.map { if (it.id == id) it.copy(size = size.coerceIn(0.02f, 0.3f)) else it },
            stickers = p.stickers.map { if (it.id == id) it.copy(size = size.coerceIn(0.04f, 0.6f)) else it }
        )
    }

    fun scaleItem(id: Long, factor: Float) {
        val p = project ?: return
        val cur = p.texts.firstOrNull { it.id == id }?.size ?: p.stickers.firstOrNull { it.id == id }?.size ?: return
        setItemSize(id, cur * factor)
    }

    fun deleteItem(id: Long) {
        change { p -> p.copy(texts = p.texts.filter { it.id != id }, stickers = p.stickers.filter { it.id != id }) }
        if (selectedItem == id) selectedItem = null
    }

    // ---------------------------------------------------------------- music / voice

    fun setMusic(uri: Uri) {
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                var name = "Music"
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) name = c.getString(0) ?: "Music"
                    }
                }
                val ext = name.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all { c -> c.isLetterOrDigit() } } ?: "audio"
                val f = EditorFiles.copyIn(ctx, uri, "music_${System.currentTimeMillis()}.$ext")
                val old = project?.musicPath
                change { it.copy(musicPath = f.absolutePath, musicName = name, soundId = "", soundUrl = "", soundBy = "") }
                if (old != null && old != f.absolutePath) File(old).delete()
            } catch (e: Exception) {
                loadError = "The song could not be added."
            }
        }
    }

    fun clearMusic() {
        val old = project?.musicPath
        change { it.copy(musicPath = null, musicName = "", soundId = "", soundUrl = "", soundBy = "", videoVolume = if (it.videoVolume == 0f) 1f else it.videoVolume) }
        if (old != null) File(old).delete()
    }

    fun setVideoVolume(v: Float) = change { it.copy(videoVolume = v) }
    fun setMusicVolume(v: Float) = change { it.copy(musicVolume = v) }
    fun setVoiceVolume(v: Float) = change { it.copy(voiceVolume = v) }

    fun setVoice(f: File) {
        val old = project?.voicePath
        change { it.copy(voicePath = f.absolutePath) }
        if (old != null && old != f.absolutePath) File(old).delete()
    }

    fun clearVoice() {
        val old = project?.voicePath
        change { it.copy(voicePath = null) }
        if (old != null) File(old).delete()
    }

    // ---------------------------------------------------------------- details

    fun setMeta(type: String? = null, title: String? = null, caption: String? = null) = change {
        it.copy(type = type ?: it.type, title = title ?: it.title, caption = caption ?: it.caption)
    }

    /** Same rules as the website, checked on the FINAL video. Null = fine. */
    fun problem(): String? {
        val p = project ?: return "Choose a video first."
        if (soundBusy) return "The sound is still being added. Wait a moment."
        if (soundError != null && lastSound != null) return "The sound was not added. Try again, or post without it."
        val len = p.outDurationMs
        val max = if (p.type == "short") SHORT_MAX_MS else LONG_MAX_MS
        if (len < 1_000L) return "The video is too short."
        if (len > max + 500) return "The video is longer than the limit (${if (p.type == "short") "2 min" else "5 min"}). Go back and trim it."
        if (p.type == "short" && !p.outPortrait) return "This is a wide (landscape) video. Please use Long."
        if (p.type == "long" && p.outPortrait && len <= SHORT_MAX_MS + 500) return "This is a Short video. Please use Short."
        return null
    }

    fun request(): UploadRequest? {
        val p = project ?: return null
        if (problem() != null) return null
        return UploadRequest(p)
    }
}
