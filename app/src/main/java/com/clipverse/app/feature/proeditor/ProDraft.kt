package com.clipverse.app.feature.proeditor

import android.content.Context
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

/**
 * The Pro editor's draft: the whole edit (clips, music, texts, pictures, layers, looks ...) saved as JSON while you work,
 * so it can be continued after leaving the editor. One draft, for the video it was started with.
 */
object ProDraft {
    private class Wrapper(val source: String, val saved: Long, val state: EditorState)

    private object UriAdapter : JsonSerializer<Uri>, JsonDeserializer<Uri> {
        override fun serialize(src: Uri, typeOfSrc: Type, context: JsonSerializationContext): JsonElement = JsonPrimitive(src.toString())
        override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): Uri = Uri.parse(json.asString)
    }

    private val gson = GsonBuilder().registerTypeHierarchyAdapter(Uri::class.java, UriAdapter).create()

    private fun file(ctx: Context) = File(File(ctx.filesDir, "proeditor").apply { mkdirs() }, "draft.json")

    fun save(ctx: Context, source: String, state: EditorState) {
        runCatching {
            val clean = state.copy(selectedClipId = null, selectedTextId = null, selectedImageId = null, selectedOverlayId = null, selectedAudio = false, selectedExtraId = null)
            val tmp = File(file(ctx).parentFile, "draft.tmp")
            tmp.writeText(gson.toJson(Wrapper(source, System.currentTimeMillis(), clean)))
            tmp.renameTo(file(ctx))
        }
    }

    private fun read(ctx: Context): Wrapper? = runCatching {
        val f = file(ctx)
        if (!f.exists()) null else gson.fromJson(f.readText(), Wrapper::class.java)
    }.getOrNull()

    fun exists(ctx: Context, source: String): Boolean = read(ctx)?.let { it.source == source && it.state.clips.isNotEmpty() } == true

    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }

    private fun readable(ctx: Context, uri: Uri): Boolean = runCatching {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    /** The saved edit for [source], with every file that is gone removed. Null when there is nothing usable. */
    fun load(ctx: Context, source: String): EditorState? {
        val w = read(ctx) ?: return null
        if (w.source != source) return null
        val s = w.state
        val clips = s.clips.filter { readable(ctx, it.uri) }
        if (clips.isEmpty()) return null
        return s.copy(
            clips = clips,
            audio = s.audio?.takeIf { readable(ctx, it.uri) },
            extraAudios = s.extraAudios.filter { readable(ctx, it.uri) },
            voice = s.voice?.takeIf { readable(ctx, it.uri) },
            images = s.images.filter { readable(ctx, it.uri) },
            overlays = s.overlays.filter { readable(ctx, it.uri) },
            lutPath = s.lutPath?.takeIf { File(it).exists() },
            selectedClipId = null, selectedTextId = null, selectedImageId = null, selectedOverlayId = null, selectedAudio = false, selectedExtraId = null
        )
    }

    /** The biggest id used by the edit, so new items never get an id that is already taken. */
    fun maxId(s: EditorState): Long {
        var m = 0L
        s.clips.forEach { m = maxOf(m, it.id) }
        s.texts.forEach { m = maxOf(m, it.id, it.groupId) }
        s.images.forEach { m = maxOf(m, it.id) }
        s.overlays.forEach { m = maxOf(m, it.id) }
        s.audio?.let { m = maxOf(m, it.id) }
        s.voice?.let { m = maxOf(m, it.id) }
        s.extraAudios.forEach { m = maxOf(m, it.id) }
        return m
    }
}
