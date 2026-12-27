package com.clipverse.app.feature.sounds

import com.clipverse.app.data.model.SoundRef
import kotlinx.coroutines.Dispatchers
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

    val moods = listOf("happy", "chill", "lofi", "romantic", "sad", "dance", "cinematic", "hip hop", "piano", "acoustic", "electronic", "rock", "sitar")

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

/**
 * Sounds of "Add sound" in the Pro editor's Music Library. Next to each file a small note (in another folder) keeps which sound it is,
 * so the posted video can say so: free songs are never muted, and the sound of a video names its maker.
 */
object SafeMusicFiles {
    private fun notes(ctx: android.content.Context) = java.io.File(ctx.filesDir, "music_safe").apply { mkdirs() }

    /** Puts the chosen part of [s] (its file [f]) into [dir] and remembers what it is. */
    suspend fun keep(ctx: android.content.Context, dir: java.io.File, s: SoundRef, f: java.io.File): java.io.File {
        val clean = s.name.ifBlank { s.by }.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(60).ifBlank { "Sound" }
        val out = java.io.File(dir, "$clean.${if (s.startMs > 0) "m4a" else f.extension.takeIf { it == "mp3" || it == "m4a" } ?: "m4a"}")
        if (s.startMs > 0) { val t = java.io.File(ctx.cacheDir, "part_${System.currentTimeMillis()}.m4a"); SoundFiles.part(ctx, f, s.startMs, 30 * 60_000L, t); withContext(Dispatchers.IO) { t.copyTo(out, true); t.delete() } }
        else withContext(Dispatchers.IO) { f.copyTo(out, true) }
        val n = java.io.File(notes(ctx), out.name + ".json")
        withContext(Dispatchers.IO) { if (s.url.startsWith("https://")) n.writeText(JSONObject().put("id", s.id).put("url", s.url).put("by", s.by).toString()) else n.delete() }
        return out
    }

    /** Which sound this file is, or null for a file of the user's own. */
    fun soundOf(ctx: android.content.Context, f: java.io.File): SoundRef? = try {
        val n = java.io.File(notes(ctx), f.name + ".json")
        if (!n.isFile || f.parentFile?.name != "music") null
        else JSONObject(n.readText()).let { o -> SoundRef(o.getString("id"), o.getString("url"), o.optString("by")) }
    } catch (e: Exception) {
        null
    }
}
