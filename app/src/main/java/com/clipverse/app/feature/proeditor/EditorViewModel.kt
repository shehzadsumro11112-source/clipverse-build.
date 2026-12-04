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
        _state.update(f)
    }

    /** Call once when a drag starts, so the whole drag is one undo step. */
    fun beginGesture() { lastKey = null; pushUndo() }

    private fun restore(target: EditorState) {
        _state.value = target.copy(
            selectedClipId = target.selectedClipId?.takeIf { id -> target.clips.any { it.id == id } },
            selectedTextId = target.selectedTextId?.takeIf { id -> target.texts.any { it.id == id } },
            selectedOverlay = target.selectedOverlay && target.overlay != null,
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

    fun selectClip(id: Long?) = _state.update { it.copy(selectedClipId = id, selectedTextId = null, selectedOverlay = false, selectedImageId = null) }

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
        mutate {
            it.copy(clips = it.clips.toMutableList().apply { set(idx, first); add(idx + 1, second) }, selectedClipId = second.id)
        }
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

    private fun updateClip(id: Long, key: String? = null, f: (Clip) -> Clip) = mutate(key) { s ->
        s.copy(clips = s.clips.map { if (it.id == id) f(it) else it })
    }

    fun setTrim(id: Long, startMs: Long, endMs: Long) = updateClip(id) { it.copy(startMs = startMs, endMs = endMs) }
    fun setSpeed(id: Long, speed: Float) = updateClip(id, "speed") { it.copy(speed = speed) }
    fun setVolume(id: Long, volume: Float) = updateClip(id, "volume") { it.copy(volume = volume) }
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
        mutate { it.copy(texts = it.texts + item, selectedTextId = item.id, selectedClipId = null, selectedOverlay = false, selectedImageId = null) }
        return item.id
    }

    private fun updateSelectedText(f: (TextItem) -> TextItem): Boolean {
        val id = _state.value.selectedTextId ?: return false
        mutate { s -> s.copy(texts = s.texts.map { if (it.id == id) f(it) else it }) }
        return true
    }

    fun updateText(id: Long, text: String) = mutate { s ->
        s.copy(texts = s.texts.map { if (it.id == id) it.copy(text = text) else it })
    }

    fun duplicateText(id: Long) = mutate { s ->
        val t = s.texts.firstOrNull { it.id == id } ?: return@mutate s
        val len = t.endMs - t.startMs
        val start = (t.startMs + len).coerceAtMost(maxOf(0L, s.totalMs - len))
        val copy = t.copy(id = ids.getAndIncrement(), startMs = start, endMs = start + len)
        s.copy(texts = s.texts + copy, selectedTextId = copy.id, selectedOverlay = false, selectedImageId = null)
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

    fun selectText(id: Long?) = _state.update { it.copy(selectedTextId = id, selectedClipId = null, selectedOverlay = false, selectedImageId = null) }
    fun removeText(id: Long) = mutate { s -> s.copy(texts = s.texts.filterNot { it.id == id }, selectedTextId = null) }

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
                mutate { s ->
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

    fun rotate() = mutate { it.copy(rotation = (it.rotation + 90) % 360) }
    fun setCrop(c: String) = mutate { it.copy(crop = c) }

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
        mutate {
            it.copy(
                filterIndex = t.filterIndex, filterIntensity = t.intensity,
                crop = if (t.crop != "orig") t.crop else it.crop,
                texts = it.texts.filter { x -> x.id != -1L } + title + sticker
            )
        }
    }

    /** Auto Reframe: centre-crops the video to 9:16 (portrait). */
    fun autoReframe() = mutate { it.copy(crop = "9:16") }

    fun setFilter(i: Int) = mutate { it.copy(filterIndex = i) }
    fun setFilterIntensity(v: Float) = mutate("intensity") { it.copy(filterIntensity = v) }
    fun toggleMirror() = mutate { it.copy(mirror = !it.mirror) }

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

    fun addImage(uri: Uri, atMs: Long) {
        viewModelScope.launch {
            val made = withContext(Dispatchers.IO) { importPicture(uri) }
            if (made == null) { toast("The picture could not be loaded"); return@launch }
            mutate { s ->
                val start = atMs.coerceIn(0L, maxOf(0L, s.totalMs - 500L))
                val end = minOf(start + 3000L, maxOf(start + 500L, s.totalMs))
                val layer = ImageLayer(ids.getAndIncrement(), Uri.fromFile(made.first), made.second, made.third, start, end)
                s.copy(
                    images = s.images + layer, selectedImageId = layer.id,
                    selectedClipId = null, selectedTextId = null, selectedOverlay = false
                )
            }
        }
    }

    fun replaceImage(id: Long, uri: Uri) {
        viewModelScope.launch {
            val made = withContext(Dispatchers.IO) { importPicture(uri) }
            if (made == null) { toast("The picture could not be loaded"); return@launch }
            mutate { s -> s.copy(images = s.images.map { if (it.id == id) it.copy(uri = Uri.fromFile(made.first), width = made.second, height = made.third) else it }) }
        }
    }

    fun selectImage(id: Long?) = _state.update {
        it.copy(selectedImageId = id, selectedClipId = null, selectedTextId = null, selectedOverlay = false)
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
                    scale = (it.scale * zoom).coerceIn(0.05f, 2f), rotation = r
                )
            }
        })
    }

    fun scaleImage(id: Long, dScale: Float) = _state.update { s ->
        s.copy(images = s.images.map { if (it.id == id) it.copy(scale = (it.scale + dScale).coerceIn(0.05f, 2f)) else it })
    }

    // ------------------------------------------------------------ video overlay (picture-in-picture)

    /** Adds [uri] as the overlay video, starting at [atMs]. One overlay at a time: a new one replaces the old. */
    fun setOverlay(uri: Uri, atMs: Long) {
        viewModelScope.launch {
            val c = withContext(Dispatchers.IO) { readClip(uri) }
            if (c == null) { toast("The video could not be loaded"); return@launch }
            mutate { s ->
                val start = atMs.coerceIn(0L, maxOf(0L, s.totalMs - 300))
                val len = minOf(c.sourceDurationMs, maxOf(300L, s.totalMs - start))
                s.copy(
                    overlay = OverlayClip(
                        ids.getAndIncrement(), uri, c.sourceDurationMs, 0L, len, c.width, c.height, timelineStartMs = start
                    ),
                    selectedOverlay = true, selectedImageId = null, selectedClipId = null, selectedTextId = null
                )
            }
        }
    }

    fun selectOverlay() = _state.update {
        if (it.overlay == null) it else it.copy(selectedOverlay = true, selectedImageId = null, selectedClipId = null, selectedTextId = null)
    }

    fun removeOverlay() = mutate { it.copy(overlay = null, selectedOverlay = false, selectedImageId = null) }

    fun toggleOverlayMute() = mutate { s -> s.copy(overlay = s.overlay?.let { it.copy(volume = if (it.volume == 0f) 1f else 0f) }) }

    fun resetOverlayLook() = mutate { s -> s.copy(overlay = s.overlay?.copy(x = 0.5f, y = 0.5f, scale = 0.5f)) }

    // --- gestures (call beginGesture() first)

    /** Moves the overlay bar on the timeline, keeping its length. */
    fun moveOverlay(startMs: Long) = _state.update { s ->
        val o = s.overlay ?: return@update s
        s.copy(overlay = o.copy(timelineStartMs = startMs.coerceIn(0L, maxOf(0L, s.totalMs - o.lengthMs))))
    }

    /** Trims the overlay bar: new left edge and/or right edge, in timeline time. */
    fun resizeOverlay(newStartMs: Long, newEndMs: Long) = _state.update { s ->
        val o = s.overlay ?: return@update s
        val head = newStartMs.coerceAtLeast(0L) - o.timelineStartMs
        val srcStart = (o.startMs + head).coerceIn(0L, o.endMs - 300)
        val tlStart = o.timelineStartMs + (srcStart - o.startMs)
        val maxLen = minOf(o.sourceDurationMs - srcStart, maxOf(300L, s.totalMs - tlStart))
        val len = (newEndMs - tlStart).coerceIn(300L, maxOf(300L, maxLen))
        s.copy(overlay = o.copy(timelineStartMs = tlStart, startMs = srcStart, endMs = srcStart + len))
    }

    /** Finger drag / pinch on the preview: dx, dy are fractions of the frame, zoom is a multiplier. */
    fun transformOverlay(dx: Float, dy: Float, zoom: Float) = _state.update { s ->
        val o = s.overlay ?: return@update s
        s.copy(overlay = o.copy(
            x = (o.x + dx).coerceIn(0f, 1f), y = (o.y + dy).coerceIn(0f, 1f),
            scale = (o.scale * zoom).coerceIn(0.1f, 1.5f)
        ))
    }

    /** Corner handle drag: change the width by [dScale] (fraction of the frame width). */
    fun resizeOverlayScale(dScale: Float) = _state.update { s ->
        val o = s.overlay ?: return@update s
        s.copy(overlay = o.copy(scale = (o.scale + dScale).coerceIn(0.1f, 1.5f)))
    }

    // ------------------------------------------------------------ audio / music library

    fun refreshLibrary() {
        viewModelScope.launch {
            _library.value = withContext(Dispatchers.IO) { MusicLibrary.list(getApplication()) }
        }
    }

    fun useTrack(track: LibraryTrack) = mutate {
        it.copy(audio = AudioItem(ids.getAndIncrement(), track.file.toUri(), track.name, track.durationMs))
    }

    fun removeAudio() = mutate { it.copy(audio = null) }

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
