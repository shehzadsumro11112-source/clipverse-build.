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
import com.google.gson.annotations.SerializedName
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

    /**
     * One project as it lies in the file. The short names are the ones that R8 gave in the app on Google Play, where the projects of the people were made:
     * they are written down here, so that no later build can give other ones and lose those projects. The long names are from test copies that were not shrunk.
     */
    private class Saved(
        @field:SerializedName(value = "a", alternate = ["id"]) val id: String,
        @field:SerializedName(value = "b", alternate = ["name"]) val name: String,
        @field:SerializedName(value = "c", alternate = ["created"]) val created: Long,
        @field:SerializedName(value = "d", alternate = ["saved"]) val saved: Long,
        @field:SerializedName(value = "e", alternate = ["sourcePath"]) val sourcePath: String,
        @field:SerializedName(value = "f", alternate = ["width"]) val width: Int,
        @field:SerializedName(value = "g", alternate = ["height"]) val height: Int,
        @field:SerializedName(value = "h", alternate = ["durationMs"]) val durationMs: Long,
        @field:SerializedName(value = "i", alternate = ["state"]) val state: EditorState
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
            s.state.lutPath?.let { out += it }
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
                val effects = MyFx.dir(ctx).absolutePath
                for (p in mine) if (p !in stillUsed && p.startsWith(appDir) && !p.startsWith(library) && !p.startsWith(effects)) runCatching { File(p).delete() }
            }
        }
    }

    // ------------------------------------------------------------------ backup (save to Google Drive / any phone)

    private fun walkStrings(e: JsonElement, f: (String) -> String?) {
        when {
            e.isJsonObject -> for ((k, v) in e.asJsonObject.entrySet().toList()) {
                if (v.isJsonPrimitive && v.asJsonPrimitive.isString) f(v.asString)?.let { e.asJsonObject.addProperty(k, it) } else walkStrings(v, f)
            }
            e.isJsonArray -> { val a = e.asJsonArray; for (i in 0 until a.size()) { val v = a[i]; if (v.isJsonPrimitive && v.asJsonPrimitive.isString) f(v.asString)?.let { a.set(i, JsonPrimitive(it)) } else walkStrings(v, f) } }
        }
    }

    private fun extOf(ctx: Context, u: Uri): String {
        val fromPath = (u.lastPathSegment ?: "").substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all { c -> c.isLetterOrDigit() } }
        if (fromPath != null) return fromPath
        val mime = runCatching { ctx.contentResolver.getType(u) }.getOrNull() ?: return "bin"
        return android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
    }

    /**
     * One backup file (.zip) with the edit AND every video, photo and sound it uses, so it can be kept in Google Drive
     * and opened again on any phone (Restore). [onProgress] 0..100. Null = it could not be made.
     */
    fun exportBackup(ctx: Context, id: String, onProgress: (Int) -> Unit = {}): File? = runCatching {
        val f = File(dir(ctx, id), "project.json")
        val tree = com.google.gson.JsonParser.parseString(synchronized(lock) { f.readText() })
        val name = (tree.asJsonObject.get("b") ?: tree.asJsonObject.get("name"))?.asString ?: id
        val media = LinkedHashMap<String, String>()        // uri -> name inside the zip
        walkStrings(tree) { v ->
            if (v.startsWith("content://") || v.startsWith("file://")) {
                media.getOrPut(v) { "cvmedia/${media.size}.${extOf(ctx, Uri.parse(v))}" }
            } else null
        }
        tree.asJsonObject.remove("sourcePath"); tree.asJsonObject.addProperty("e", "")
        val outDir = File(ctx.cacheDir, "backup").apply { deleteRecursively(); mkdirs() }
        val out = File(outDir, "ClipVerse-project-" + name.filter { it.isLetterOrDigit() || it == '-' } + ".zip")
        val sizes = media.keys.map { u -> runCatching { ctx.contentResolver.openAssetFileDescriptor(Uri.parse(u), "r")?.use { it.length } }.getOrNull()?.coerceAtLeast(1L) ?: 1L }
        val total = sizes.sum().coerceAtLeast(1L)
        var done = 0L
        java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { zip ->
            zip.setLevel(1)
            zip.putNextEntry(java.util.zip.ZipEntry("project.json")); zip.write(tree.toString().toByteArray()); zip.closeEntry()
            val buf = ByteArray(256 * 1024)
            media.entries.forEachIndexed { i, (u, entry) ->
                val input = runCatching { ctx.contentResolver.openInputStream(Uri.parse(u)) }.getOrNull() ?: return@forEachIndexed
                input.use { ins ->
                    zip.putNextEntry(java.util.zip.ZipEntry(entry))
                    while (true) {
                        val n = ins.read(buf); if (n < 0) break
                        zip.write(buf, 0, n); done += n
                        onProgress((done * 100 / total).toInt().coerceIn(0, 99))
                    }
                    zip.closeEntry()
                }
                if (i == media.size - 1) onProgress(100)
            }
        }
        out
    }.onFailure { com.clipverse.app.core.util.CrashReport.crumb("backup failed: ${it.message}") }.getOrNull()

    /** Restores a backup .zip made by [exportBackup] as a new project. Returns its id, or null when the file is not a ClipVerse backup. */
    fun importBackup(ctx: Context, zipUri: Uri): String? = runCatching {
        val id = newId()
        val mediaDir = File(File(ctx.filesDir, "imported"), id).apply { mkdirs() }
        var json: String? = null
        ctx.contentResolver.openInputStream(zipUri)!!.use { raw ->
            java.util.zip.ZipInputStream(raw.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val n = e.name
                    when {
                        n == "project.json" -> json = zip.readBytes().toString(Charsets.UTF_8)
                        n.startsWith("cvmedia/") && !n.contains("..") && !e.isDirectory ->
                            File(mediaDir, n.removePrefix("cvmedia/").substringAfterLast('/')).outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        }
        val tree = com.google.gson.JsonParser.parseString(json ?: error("no project.json"))
        walkStrings(tree) { v -> if (v.startsWith("cvmedia/")) Uri.fromFile(File(mediaDir, v.removePrefix("cvmedia/"))).toString() else null }
        val o = tree.asJsonObject
        listOf("a", "id", "d", "saved", "e", "sourcePath").forEach { o.remove(it) }
        o.addProperty("a", id)
        o.addProperty("d", System.currentTimeMillis())
        o.addProperty("e", "")
        val saved = gson.fromJson(tree, Saved::class.java) ?: error("bad project")
        if (saved.state.clips.isEmpty()) error("empty project")
        val source = saved.state.clips.first().uri.path ?: ""
        o.addProperty("e", source)
        synchronized(lock) {
            val d = dir(ctx, id).apply { mkdirs() }
            File(d, "project.json").writeText(tree.toString())
        }
        save(ctx, id, source, saved.state)            // makes the thumbnail (keeps the name)
        id
    }.onFailure { com.clipverse.app.core.util.CrashReport.crumb("restore failed: ${it.message}") }.getOrNull()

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
