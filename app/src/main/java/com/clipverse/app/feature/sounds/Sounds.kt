package com.clipverse.app.feature.sounds

import android.content.Context
import com.clipverse.app.data.model.SoundRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** One line of the page "Add sound". [uses] = videos made with it, [best] = where its best part begins, [by] = what a video that uses it says. */
data class Sound(
    val id: String, val url: String, val title: String, val artist: String, val by: String, val ms: Long = 0L, val uses: Int = 0,
    val group: String = "", val emoji: String = "", val c1: Long = 0xFFD13FC8, val c2: Long = 0xFF8B3DF0, val uid: String = "", val best: Long = 0L
) {
    /** a song everybody may use (never muted); otherwise the sound of somebody's video */
    val song: Boolean get() = isSafeSoundId(id)
    fun ref(startMs: Long = best) = SoundRef(id, url, by, startMs, if (song) title else "$title · $artist")
    fun json(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("artist", artist).put("by", by).put("ms", ms).put("emoji", emoji).put("c1", c1).put("c2", c2).put("uid", uid).put("best", best)

    companion object {
        fun of(o: JSONObject): Sound? = Sound(
            o.optString("id"), o.optString("url"), o.optString("title"), o.optString("artist"), o.optString("by"), o.optLong("ms"), emoji = o.optString("emoji"),
            c1 = o.optLong("c1", 0xFFD13FC8), c2 = o.optLong("c2", 0xFF8B3DF0), uid = o.optString("uid"), best = o.optLong("best")
        ).takeIf { it.url.startsWith("https://") }

        /** what is only known by its name: "Title · Artist (CC BY 3.0)" for a song, the name of the person for the sound of a video */
        fun of(r: SoundRef, uid: String = "", ms: Long = 0L, uses: Int = 0): Sound =
            if (isSafeSoundId(r.id)) Sound(r.id, r.url, r.by.substringBefore(" · "), r.by.substringAfter(" · ", "Free music"), r.by, ms, uses)
            else Sound(r.id, r.url, "Original sound", r.by.ifBlank { "ClipVerse" }, r.by, ms, uses, uid = uid)

        fun of(t: SafeMusicApi.Track) = Sound(t.id, t.url, t.title, t.artist, t.by, t.ms)
    }
}

/** what is shown for a chosen sound: the name of the song, or whose sound it is */
val SoundRef.label: String get() = name.ifBlank { if (isSafeSoundId(id)) by.substringBefore(" · ") else by.ifBlank { "Original" } + " - original audio" }

/** The lists of the page, from ClipVerse's own server: our own beats (public/desi) and the most used sounds. */
object SoundApi {
    private const val BASE = "https://account.clipverse.duckdns.org"
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    class Beats(val groups: List<String>, val items: List<Sound>)

    @Volatile var beats: Beats? = null
        internal set
    @Volatile internal var hot: Pair<Long, List<Sound>>? = null

    private fun get(path: String): String = client.newCall(Request.Builder().url(BASE + path).build()).execute().use { r ->
        if (!r.isSuccessful) throw IllegalStateException("The sounds are not answering. Try again."); r.body?.string().orEmpty()
    }

    fun parseBeats(text: String, base: String = "$BASE/desi/"): Beats {
        val o = JSONObject(text); val artist = o.optString("artist", "ClipVerse Beats"); val l = o.getJSONArray("items"); val g = o.getJSONArray("groups")
        fun color(s: String) = 0xFF000000L or s.removePrefix("#").toLong(16)
        return Beats((0 until g.length()).map { g.getString(it) }, (0 until l.length()).map { i ->
            val x = l.getJSONObject(i); val title = x.getString("title"); val by = x.optString("artist").ifBlank { artist }      // a sung song has its own line ("ClipVerse AI Songs")
            Sound(x.getString("id"), base + x.getString("file"), title, by, "$title · $by", x.optLong("ms"), group = x.optString("group"), emoji = x.optString("emoji"), c1 = color(x.optString("c1", "#D13FC8")), c2 = color(x.optString("c2", "#8B3DF0")), best = x.optLong("best"))
        })
    }

    /** our own beats; the last list is kept on the phone, so the page also opens with bad internet */
    suspend fun beats(ctx: Context): Beats = beats ?: withContext(Dispatchers.IO) {
        val f = File(ctx.filesDir, "beats.json")
        val text = try { get("/desi/list.json").also { parseBeats(it); runCatching { f.writeText(it) } } } catch (e: CancellationException) { throw e } catch (e: Exception) { if (f.isFile) f.readText() else throw e }
        parseBeats(text).also { beats = it }
    }

    fun parseHot(text: String): List<Sound> {
        val l = JSONObject(text).getJSONArray("items")
        return (0 until l.length()).mapNotNull { i -> l.optJSONObject(i)?.let { o -> Sound.of(SoundRef(o.optString("id"), o.optString("url"), o.optString("by")), o.optString("uid"), o.optLong("ms"), o.optInt("uses")) } }.filter { it.url.startsWith("https://") && it.id.isNotBlank() }
    }

    /** the sounds of ClipVerse's videos that people use most */
    suspend fun hot(): List<Sound> {
        hot?.let { (at, l) -> if (System.currentTimeMillis() - at < 10 * 60_000) return l }
        return withContext(Dispatchers.IO) { parseHot(get("/sounds/hot")) }.also { hot = System.currentTimeMillis() to it }
    }
}

/** What was used last, and (for people without an account) what they saved: only on this phone. */
object SoundShelf {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sounds", Context.MODE_PRIVATE)
    private fun read(ctx: Context, key: String): List<Sound> = runCatching { JSONArray(prefs(ctx).getString(key, "[]")).let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(Sound::of) } } }.getOrDefault(emptyList())
    private fun write(ctx: Context, key: String, l: List<Sound>) = prefs(ctx).edit().putString(key, JSONArray(l.map { it.json() }).toString()).apply()

    fun recent(ctx: Context) = read(ctx, "recent")
    fun used(ctx: Context, s: Sound) = write(ctx, "recent", (listOf(s) + recent(ctx).filter { it.url != s.url }).take(30))
    fun saved(ctx: Context) = read(ctx, "saved")
    /** true = it is saved now */
    fun toggle(ctx: Context, s: Sound): Boolean { val l = saved(ctx); val on = l.none { it.url == s.url }; write(ctx, "saved", if (on) (listOf(s) + l).take(100) else l.filter { it.url != s.url }); return on }
    /** a beat or a song that was seen before keeps its picture in "Saved" */
    fun known(ctx: Context, r: SoundRef): Sound = SoundApi.beats?.items?.firstOrNull { it.id == r.id } ?: (recent(ctx) + saved(ctx)).firstOrNull { it.url == r.url } ?: Sound.of(r)
}
