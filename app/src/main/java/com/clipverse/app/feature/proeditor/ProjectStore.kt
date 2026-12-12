package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import java.io.File
import java.lang.reflect.Type
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saved editing projects (like CapCut's project list on the Edit home):
 * every edit is saved by itself while you work (filesDir/projects/<id>/project.json + thumb.jpg) and can be opened again,
 * exactly where it was left, or removed. The source video files of a saved project are never deleted by "new video".
 */
object ProjectStore {
    /** What the Edit home shows for one project. */
    data class Meta(
        val id: String, val name: String, val savedAt: Long, val durationMs: Long, val clipCount: Int,
        val thumb: File?, val sourcePath: String, val width: Int, val height: Int
    )

    private class Saved(
        val id: String, val name: String, val created: Long, val saved: Long,
        val sourcePath: String, val width: Int, val height: Int, val durationMs: Long,
        val state: EditorState
    )

    private object UriAdapter : JsonSerializer<Uri>, JsonDeserializer<Uri> {
        override fun serialize(src: Uri, typeOfSrc: Type, context: JsonSerializationContext): JsonElement = JsonPrimitive(src.toString())
        override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): Uri = Uri.parse(json.asString)
    }

    private val gson = GsonBuilder().registerTypeHierarchyAdapter(Uri::class.java, UriAdapter).create()
    private val lock = Any()

    private fun root(ctx: Context) = File(ctx.filesDir, "projects").apply { mkdirs() }
    private fun dir(ctx: Context, id: String) = File(root(ctx), id.filter { it.isLetterOrDigit() || it == '_' || it == '-' })

    /** A new project id, e.g. "1212-03" style names come from the date + a counter. */
    fun newId(): String = "p" + System.currentTimeMillis()

    private fun newName(ctx: Context): String {
        val day = SimpleDateFormat("MMdd", Locale.US).format(Date())
        val n = list(ctx).count { it.name.startsWith(day) } + 1
        return "$day-" + n.toString().padStart(2, '0')
    }

    private fun read(f: File): Saved? = runCatching { gson.fromJson(f.readText(), Saved::class.java) }.getOrNull()

    /** Saves the whole edit of project [id] (called a moment after every change). */
    fun save(ctx: Context, id: String, sourcePath: String, state: EditorState) {
        if (state.clips.isEmpty()) return
        synchronized(lock) {
            runCatching {
                val d = dir(ctx, id).apply { mkdirs() }
                val f = File(d, "project.json")
                val old = if (f.exists()) read(f) else null
                val clean = state.copy(selectedClipId = null, selectedTextId = null, selectedImageId = null, selectedOverlayId = null, selectedAudio = false, selectedExtraId = null)
                val first = state.clips.first()
                val s = Saved(
                    id = id, name = old?.name ?: newName(ctx), created = old?.created ?: System.currentTimeMillis(), saved = System.currentTimeMillis(),
                    sourcePath = sourcePath, width = first.width, height = first.height, durationMs = state.totalMs, state = clean
                )
                keepAccess(ctx, clean)
                val tmp = File(d, "project.tmp")
                tmp.writeText(gson.toJson(s))
                tmp.renameTo(f)
                // thumbnail = first frame of the first clip (made again when the first clip changes)
                val key = "${first.uri}@${first.startMs}"
                val keyFile = File(d, "thumb.key")
                val thumb = File(d, "thumb.jpg")
                if (!thumb.exists() || runCatching { keyFile.readText() }.getOrNull() != key) {
                    frame(ctx, first.uri, first.startMs)?.let { b ->
                        thumb.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                        keyFile.writeText(key)
                    }
                }
            }
        }
    }

    private val asked = HashSet<String>()

    /** Videos / photos picked with the phone's picker: ask Android to keep our access after a restart, so the project still opens. */
    private fun keepAccess(ctx: Context, st: EditorState) {
        val uris = st.clips.map { it.uri } + st.overlays.map { it.uri } + st.images.map { it.uri } +
            listOfNotNull(st.audio?.uri, st.voice?.uri) + st.extraAudios.map { it.uri }
        uris.filter { it.scheme == "content" && asked.add(it.toString()) }.forEach { u ->
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    private fun frame(ctx: Context, uri: Uri, ms: Long): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val b = if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 240, 240)
            else r.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            b?.let { if (it.width > 320 || it.height > 320) Bitmap.createScaledBitmap(it, 240, (240f * it.height / it.width).toInt().coerceAtLeast(1), true) else it }
        } finally { runCatching { r.release() } }
    }.getOrNull()

    /** All saved projects, newest first. (The old single draft of earlier versions becomes a project once.) */
    fun list(ctx: Context): List<Meta> {
        migrateOldDraft(ctx)
        return root(ctx).listFiles()?.mapNotNull { d ->
            val f = File(d, "project.json")
            if (!f.exists()) return@mapNotNull null
            val s = read(f) ?: return@mapNotNull null
            Meta(s.id, s.name, s.saved, s.durationMs, s.state.clips.size, File(d, "thumb.jpg").takeIf { it.exists() }, s.sourcePath, s.width, s.height)
        }?.sortedByDescending { it.savedAt } ?: emptyList()
    }

    /**
     * The video file the editor opens this project with: the saved source video, or (when that is gone) the first clip that is
     * still on the phone as a file. Null = nothing of this project can be opened any more.
     */
    fun openableSource(ctx: Context, m: Meta): String? {
        if (File(m.sourcePath).exists()) return m.sourcePath
        val s = read(File(dir(ctx, m.id), "project.json")) ?: return null
        s.state.clips.forEach { c -> if (c.uri.scheme == "file") c.uri.path?.let { if (File(it).exists()) return it } }
        return null
    }

    fun meta(ctx: Context, id: String): Meta? = list(ctx).firstOrNull { it.id == id }

    private fun readable(ctx: Context, uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") File(uri.path ?: "").exists()
        else ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    /** The saved edit, with every file that is gone removed. Null when nothing usable is left. */
    fun load(ctx: Context, id: String): EditorState? {
        val s = read(File(dir(ctx, id), "project.json")) ?: return null
        val st = s.state
        val clips = st.clips.filter { readable(ctx, it.uri) }
        if (clips.isEmpty()) return null
        return st.copy(
            clips = clips,
            overlays = st.overlays.filter { readable(ctx, it.uri) },
            images = st.images.filter { readable(ctx, it.uri) },
            audio = st.audio?.takeIf { readable(ctx, it.uri) },
            extraAudios = st.extraAudios.filter { readable(ctx, it.uri) },
            voice = st.voice?.takeIf { readable(ctx, it.uri) }
        )
    }

    /** Every file path (file:// clips, layers, sounds and the source video) that any saved project still needs. */
    fun usedPaths(ctx: Context): Set<String> {
        val out = HashSet<String>()
        root(ctx).listFiles()?.forEach { d ->
            val s = read(File(d, "project.json")) ?: return@forEach
            out += s.sourcePath
            fun add(u: Uri?) { if (u?.scheme == "file") u.path?.let { out += it } }
            s.state.clips.forEach { add(it.uri) }
            s.state.overlays.forEach { add(it.uri) }
            s.state.images.forEach { add(it.uri) }
            add(s.state.audio?.uri); s.state.extraAudios.forEach { add(it.uri) }; add(s.state.voice?.uri)
        }
        return out
    }

    /** Removes the project and the copied files only it used (gallery originals are never touched). */
    fun delete(ctx: Context, id: String) {
        synchronized(lock) {
            val d = dir(ctx, id)
            val s = read(File(d, "project.json"))
            runCatching { d.deleteRecursively() }
            if (s != null) {
                val stillUsed = usedPaths(ctx)
                val mine = HashSet<String>()
                mine += s.sourcePath
                fun add(u: Uri?) { if (u?.scheme == "file") u.path?.let { mine += it } }
                s.state.clips.forEach { add(it.uri) }; s.state.overlays.forEach { add(it.uri) }; s.state.images.forEach { add(it.uri) }
                add(s.state.audio?.uri); s.state.extraAudios.forEach { add(it.uri) }; add(s.state.voice?.uri)
                val appDir = ctx.filesDir.absolutePath
                val library = runCatching { MusicLibrary.dir(ctx).absolutePath }.getOrDefault("\u0000")
                for (p in mine) if (p !in stillUsed && p.startsWith(appDir) && !p.startsWith(library)) runCatching { File(p).delete() }
            }
        }
    }

    private fun migrateOldDraft(ctx: Context) {
        val old = File(File(ctx.filesDir, "proeditor"), "draft.json")
        if (!old.exists()) return
        val text = runCatching { old.readText() }.getOrNull()
        runCatching { old.delete() }                 // first, so the save below cannot come back here
        if (text != null) runCatching {
            val o = com.google.gson.JsonParser.parseString(text).asJsonObject
            val source = o.get("source")?.asString ?: ""
            val state = gson.fromJson(o.get("state"), EditorState::class.java)
            if (state != null && state.clips.isNotEmpty()) save(ctx, newId(), source, state)
        }
    }
}
