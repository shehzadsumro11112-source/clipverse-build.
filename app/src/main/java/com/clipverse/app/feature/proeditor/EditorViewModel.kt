package com.clipverse.app.feature.proeditor

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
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
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Holds the project (EditorState) and every edit operation. UI never edits lists directly. */
class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private val _library = MutableStateFlow<List<LibraryTrack>>(emptyList())
    val library: StateFlow<List<LibraryTrack>> = _library.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val exporter = ExportManager(app)
    var captionProvider: AutoCaptionProvider = NotConfiguredCaptionProvider

    private val ids = AtomicLong(1)

    /** Path of the video the editor was started with (so edits survive leaving and coming back). */
    var loadedFor: String? = null
    var musicFor: String? = null

    fun toast(msg: String) { _messages.tryEmit(msg) }

    fun reset() { _state.value = EditorState() }

    fun clearAll() { loadedFor = null; reset() }

    // ------------------------------------------------------------ clips

    fun addVideos(uris: List<Uri>) {
        viewModelScope.launch {
            val clips = withContext(Dispatchers.IO) { uris.mapNotNull { readClip(it) } }
            if (clips.isEmpty()) { toast("The video could not be loaded"); return@launch }
            _state.update { it.copy(clips = it.clips + clips) }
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

    fun selectClip(id: Long?) = _state.update { it.copy(selectedClipId = id) }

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
        val first = c.copy(endMs = cut)
        val second = c.copy(id = ids.getAndIncrement(), startMs = cut)
        _state.update {
            it.copy(clips = it.clips.toMutableList().apply { set(idx, first); add(idx + 1, second) }, selectedClipId = second.id)
        }
    }

    fun deleteClip(id: Long) = _state.update { s ->
        s.copy(clips = s.clips.filterNot { it.id == id }, selectedClipId = null)
    }

    fun duplicateClip(id: Long) = _state.update { s ->
        val i = s.clips.indexOfFirst { it.id == id }
        if (i < 0) s else {
            val copy = s.clips[i].copy(id = ids.getAndIncrement())
            s.copy(clips = s.clips.toMutableList().apply { add(i + 1, copy) }, selectedClipId = copy.id)
        }
    }

    private fun updateClip(id: Long, f: (Clip) -> Clip) = _state.update { s ->
        s.copy(clips = s.clips.map { if (it.id == id) f(it) else it })
    }

    fun setTrim(id: Long, startMs: Long, endMs: Long) = updateClip(id) { it.copy(startMs = startMs, endMs = endMs) }
    fun setSpeed(id: Long, speed: Float) = updateClip(id) { it.copy(speed = speed) }
    fun setVolume(id: Long, volume: Float) = updateClip(id) { it.copy(volume = volume) }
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
        _state.update { it.copy(texts = it.texts + item, selectedTextId = item.id) }
        return item.id
    }

    private fun updateSelectedText(f: (TextItem) -> TextItem): Boolean {
        val id = _state.value.selectedTextId ?: return false
        _state.update { s -> s.copy(texts = s.texts.map { if (it.id == id) f(it) else it }) }
        return true
    }

    fun updateText(id: Long, text: String) = _state.update { s ->
        s.copy(texts = s.texts.map { if (it.id == id) it.copy(text = text) else it })
    }

    fun selectText(id: Long?) = _state.update { it.copy(selectedTextId = id) }
    fun removeText(id: Long) = _state.update { s -> s.copy(texts = s.texts.filterNot { it.id == id }, selectedTextId = null) }

    fun setStyle(i: Int) { if (!updateSelectedText { it.copy(styleIndex = i, colorArgb = null) }) toast("Add or select a text first") }
    fun setFont(i: Int) { if (!updateSelectedText { it.copy(fontIndex = i) }) toast("Add or select a text first") }
    fun setColor(argb: Int?) { if (!updateSelectedText { it.copy(colorArgb = argb) }) toast("Add or select a text first") }

    /** Tries the connected speech-to-text engine; with none connected it tells the user what is missing. */
    fun autoCaptions(lang: CaptionLang) {
        val clip = _state.value.clips.firstOrNull() ?: return
        viewModelScope.launch {
            toast("${lang.label} captions are being created...")
            try {
                val lines = captionProvider.transcribe(clip.uri, lang)
                _state.update { s ->
                    val items = lines.map {
                        TextItem(ids.getAndIncrement(), it.text, TextKind.CAPTION, it.startMs, it.endMs, sizeFrac = 0.05f, y = 0.82f)
                    }
                    s.copy(texts = s.texts + items)
                }
            } catch (e: UnsupportedOperationException) {
                toast("Auto captions are coming soon. You can add captions by hand for now.")
            } catch (e: Exception) {
                toast("Captions fail: ${e.message}")
            }
        }
    }

    // ------------------------------------------------------------ filters / overlays

    fun rotate() = _state.update { it.copy(rotation = (it.rotation + 90) % 360) }
    fun setCrop(c: String) = _state.update { it.copy(crop = c) }

    /** Template = filter + title + sticker (+ optional crop) in one tap. */
    fun applyTemplate(t: EditorTemplate, positionMs: Long) {
        val total = _state.value.totalMs
        val end = minOf(total, positionMs + 3000).coerceAtLeast(positionMs + 500)
        val title = TextItem(
            id = ids.getAndIncrement(), text = t.title, kind = TextKind.TEXT, startMs = positionMs, endMs = end,
            styleIndex = t.titleStyle, sizeFrac = 0.09f, y = 0.2f
        )
        val sticker = TextItem(
            id = ids.getAndIncrement(), text = t.sticker, kind = TextKind.STICKER, startMs = positionMs, endMs = end,
            sizeFrac = 0.16f, y = 0.75f
        )
        _state.update {
            it.copy(
                filterIndex = t.filterIndex, filterIntensity = t.intensity,
                crop = if (t.crop != "orig") t.crop else it.crop,
                texts = it.texts.filter { x -> x.id != -1L } + title + sticker
            )
        }
    }

    /** Auto Reframe: centre-crops the video to 9:16 (portrait). */
    fun autoReframe() = _state.update { it.copy(crop = "9:16") }

    fun setFilter(i: Int) = _state.update { it.copy(filterIndex = i) }
    fun setFilterIntensity(v: Float) = _state.update { it.copy(filterIntensity = v) }
    fun toggleMirror() = _state.update { it.copy(mirror = !it.mirror) }
    fun setPhotoOverlay(uri: Uri) = _state.update { it.copy(photo = PhotoOverlay(uri)) }

    // ------------------------------------------------------------ audio / music library

    fun refreshLibrary() {
        viewModelScope.launch {
            _library.value = withContext(Dispatchers.IO) { MusicLibrary.list(getApplication()) }
        }
    }

    fun useTrack(track: LibraryTrack) = _state.update {
        it.copy(audio = AudioItem(ids.getAndIncrement(), track.file.toUri(), track.name, track.durationMs))
    }

    fun removeAudio() = _state.update { it.copy(audio = null) }

    /** Music that was chosen before the editor opened ("Use this sound"): the video's own sound is turned off. */
    fun setStartMusic(file: File, name: String, muteVideo: Boolean) {
        viewModelScope.launch {
            var tries = 0
            while (_state.value.clips.isEmpty() && tries < 50) { delay(100); tries++ }
            val dur = withContext(Dispatchers.IO) { MusicLibrary.durationOf(file) }
            _state.update { s ->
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
            _state.update { it.copy(voice = AudioItem(ids.getAndIncrement(), file.toUri(), "Voice-over", dur)) }
        }
    }

    fun removeVoice() = _state.update { it.copy(voice = null) }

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
