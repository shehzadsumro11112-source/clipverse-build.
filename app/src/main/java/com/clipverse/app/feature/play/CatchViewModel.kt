package com.clipverse.app.feature.play

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.feature.proeditor.ExportManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One clip of a chain on this phone. [leave] = null: this person kept the thing, the chain ends here. */
class Clip(val file: String, val name: String, val city: String, val leave: Leave?, val ms: Long, /** its code on the server */ val code: String = "", val key: String = "", val url: String = "")

/** One thing that goes from hand to hand. */
class Chain(val id: String, val thing: Thing, val clips: List<Clip>, val at: Long, /** the friends who caught the last clip, as the server told */ val kids: List<NodeKid> = emptyList()) {
    val last: Clip? get() = clips.lastOrNull()
    val open: Boolean get() = last?.leave != null
    fun with(clips: List<Clip> = this.clips, kids: List<NodeKid> = this.kids, at: Long = this.at) = Chain(id, thing, clips, at, kids)
    val people: Int get() = clips.map { it.name.trim().lowercase() }.distinct().size
    val cities: List<String> get() = clips.map { it.city.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    /** Shehzad → Ali → Sara */
    val names: String get() = clips.joinToString("  →  ") { it.name.ifBlank { "?" } }
}

/** Where chains are kept: clips as files, everything else as one small JSON file. */
class CatchBox(private val dir: File) {
    private val list = File(dir, "chains.json"); private val clips = File(dir, "clips")
    fun clip(name: String) = File(clips.apply { mkdirs() }, name)
    fun load(): List<Chain> = runCatching {
        val a = JSONArray(list.readText()); (0 until a.length()).mapNotNull { i -> runCatching { read(a.getJSONObject(i)) }.getOrNull() }.filter { c -> c.clips.isNotEmpty() && c.clips.any { clip(it.file).exists() } }
    }.getOrDefault(emptyList())
    fun save(all: List<Chain>) {
        dir.mkdirs(); val a = JSONArray(); all.forEach { a.put(write(it)) }; val tmp = File(dir, "chains.tmp"); tmp.writeText(a.toString()); if (!tmp.renameTo(list)) { list.writeText(a.toString()); tmp.delete() }
        // files that no chain needs any more
        val used = all.flatMap { c -> c.clips.map { it.file } }.toSet(); val old = System.currentTimeMillis() - 3600_000L; clips.listFiles()?.forEach { if (it.name !in used && it.lastModified() < old) it.delete() }
    }
    companion object {
        fun write(c: Chain): JSONObject = JSONObject().put("id", c.id).put("thing", c.thing.id).put("at", c.at)
            .put("clips", JSONArray().apply { c.clips.forEach { k -> put(JSONObject().put("file", k.file).put("name", k.name).put("city", k.city).put("ms", k.ms).put("code", k.code).put("key", k.key).put("url", k.url).apply { k.leave?.let { put("way", it.way.id).put("y", it.y.toDouble()).put("turn", it.turn.toDouble()) } }) } })
            .put("kids", JSONArray().apply { c.kids.forEach { k -> put(JSONObject().put("code", k.code).put("name", k.name).put("city", k.city).put("ended", k.ended).put("at", k.at)) } })
        fun read(j: JSONObject): Chain {
            val a = j.getJSONArray("clips"); val b = j.optJSONArray("kids") ?: JSONArray()
            return Chain(j.getString("id"), Thing.of(j.optString("thing")), (0 until a.length()).map { i -> val k = a.getJSONObject(i); Clip(k.getString("file"), k.optString("name"), k.optString("city"), if (k.has("way")) Leave(Way.of(k.optString("way")), k.optDouble("y", .45).toFloat(), k.optDouble("turn", .0).toFloat()) else null, k.optLong("ms"), k.optString("code"), k.optString("key"), k.optString("url")) },
                j.optLong("at"), (0 until b.length()).map { i -> val k = b.getJSONObject(i); NodeKid(k.getString("code"), k.optString("name"), k.optString("city"), k.optBoolean("ended"), k.optLong("at")) })
        }
    }
}

/** What goes on in Catch It: the thing, the people, the clips, the links and the film. */
class CatchViewModel(app: Application) : AndroidViewModel(app) {
    enum class Step { HOME, CAMERA, CHAIN, FILM }

    private val me = PlayMe(app); private val box = CatchBox(File(app.filesDir, "catch"))
    var step by mutableStateOf(Step.HOME)
    var thing by mutableStateOf(Thing.of(me.thing.ifBlank { Thing.SLIPPER.id })); private set
    var name by mutableStateOf(me.name); private set
    var city by mutableStateOf(me.city); private set
    /** the person who catches now on this phone, when it is passed on */
    var guestName by mutableStateOf(""); var guestCity by mutableStateOf("")
    /** the phone was passed to somebody else */
    var passed by mutableStateOf(false); private set

    val chains = mutableStateListOf<Chain>()
    var chain by mutableStateOf<Chain?>(null); private set
    /** the clip out of which the thing comes; null = the first throw */
    val from: Clip? get() = chain?.last

    /** something is on its way: text and percent (-1 = unknown) */
    var busy by mutableStateOf<String?>(null); private set
    var percent by mutableIntStateOf(-1); private set
    var problem by mutableStateOf<String?>(null)
    private var job: Job? = null

    var film by mutableStateOf<File?>(null); private set
    var saved by mutableStateOf(false)
    val withAd: Boolean get() = !ProAccess.isPaidPro && me.films > 0

    init { viewModelScope.launch { val l = withContext(Dispatchers.IO) { box.load() }; chains.addAll(l) } }

    fun choose(t: Thing) { thing = t; me.thing = t.id }
    fun name(v: String) { name = v.take(22); me.name = name.trim() }
    fun city(v: String) { city = v.take(22); me.city = city.trim() }
    fun file(c: Clip) = box.clip(c.file)
    fun newFile() = box.clip("m${System.currentTimeMillis()}.mp4")

    /** the first throw of a new chain */
    fun begin() { chain = null; passed = false; step = Step.CAMERA }
    /** the next person on this phone catches the last clip */
    fun pass() { passed = true; guestName = ""; guestCity = city; step = Step.CAMERA }
    /** this person catches what a friend threw */
    fun catchIt() { passed = false; step = Step.CAMERA }
    fun open(c: Chain) { chain = c; problem = null; step = Step.CHAIN; refresh(c) }
    fun home() { job?.cancel(); busy = null; problem = null; chain = null; film = null; step = Step.HOME }

    val catcherName: String get() = if (passed) guestName else name
    val catcherCity: String get() = if (passed) guestCity else city

    /** A clip was recorded. */
    fun taken(file: File, leave: Leave?, ms: Long) {
        val clip = Clip(file.name, catcherName.trim().ifBlank { "Player ${(chain?.clips?.size ?: 0) + 1}" }, catcherCity.trim(), leave, ms); val c = chain
        val now = System.currentTimeMillis(); val next = if (c == null) Chain("c$now", thing, listOf(clip), now) else Chain("c$now", c.thing, c.clips + clip, now)
        chain = next; film = null; put(next, c?.takeIf { it.last?.code.isNullOrBlank() }); step = Step.CHAIN
    }
    /** the last clip again */
    fun retake() {
        val c = chain ?: return; val rest = c.clips.dropLast(1); remove(c); problem = null
        chain = if (rest.isEmpty()) null else Chain("c${System.currentTimeMillis()}", c.thing, rest, c.at).also { put(it, null) }; step = Step.CAMERA
    }

    /** keeps [c]; [instead] = the older form of the same chain */
    private fun put(c: Chain, instead: Chain?) {
        chains.removeAll { it.id == c.id || it.id == instead?.id }; chains.add(0, c); while (chains.size > KEEP) chains.removeAt(chains.size - 1); store()
    }
    fun remove(c: Chain) { chains.removeAll { it.id == c.id }; store() }
    private fun store() { val all = chains.toList(); viewModelScope.launch(Dispatchers.IO) { runCatching { box.save(all) }.onFailure { Log.w("Catch", "save", it) } } }

    private fun work(what: String, block: suspend () -> Unit) {
        job?.cancel(); busy = what; percent = -1; problem = null
        job = viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: TogetherProblem) { problem = e.message } catch (e: Throwable) { Log.w("Catch", what, e); problem = "Something went wrong. Please try again." }
            busy = null
        }
    }
    fun cancel() { job?.cancel(); job = null; busy = null }

    /** Brings the last clips to the server and gives the link for the friend. */
    fun send(onLink: (String, String) -> Unit) {
        val c = chain ?: return; val last = c.last ?: return
        if (last.code.isNotBlank()) { onLink(TogetherApi.link("c", last.code), words(c)); return }
        work("Making the link") {
            // clips that were made on this phone one after the other go up in their order
            var now = c; val open = now.clips.count { it.code.isBlank() }; var done = 0
            for (i in now.clips.indices) {
                val k = now.clips[i]; if (k.code.isNotBlank()) continue
                val id = TogetherApi.upload(box.clip(k.file), "catch") { p -> percent = (done * 100 + p) / open }
                val (code, key) = TogetherApi.addCatch(id, now.clips.getOrNull(i - 1)?.code?.takeIf { it.isNotBlank() }, now.thing, k.name, k.city, k.leave, k.ms); done++
                now = now.with(clips = now.clips.toMutableList().also { it[i] = Clip(k.file, k.name, k.city, k.leave, k.ms, code, key) }); chain = now; put(now, null)
            }
            onLink(TogetherApi.link("c", now.last!!.code), words(now))
        }
    }
    fun words(c: Chain): String {
        val l = c.last!!; val url = TogetherApi.link("c", l.code)
        return if (l.leave == null) "${c.thing.emoji} ${c.people} people threw ${c.thing.said} from phone to phone. See the film: $url"
        else "${c.thing.emoji} I threw ${c.thing.said} at you! It flies out of my video into your camera. Catch it with your hand before it hits you:\n$url"
    }

    /** Opens what a link or a code leads to. */
    fun openCode(code: String) {
        chain = null; step = Step.CHAIN
        work("Opening the throw") {
            val n = TogetherApi.getCatch(code); val last = n.path.last()
            // only the last clip is needed to catch; the others are loaded for the film
            val clips = n.path.map { p -> Clip(local(p), p.name, p.city, p.leave, p.ms, p.code, chains.firstNotNullOfOrNull { c -> c.clips.firstOrNull { it.code == p.code && it.key.isNotBlank() }?.key }.orEmpty(), p.url) }
            TogetherApi.download(last.url, box.clip(clips.last().file)) { percent = it }
            val c = Chain("s$code", n.thing, clips, System.currentTimeMillis(), n.kids); chain = c; put(c, null)
        }
    }
    /** the clip may already be on this phone */
    private fun local(p: NodeClip): String = chains.firstNotNullOfOrNull { c -> c.clips.firstOrNull { it.code == p.code && box.clip(it.file).exists() }?.file } ?: "s${p.code}.mp4"

    /** Did a friend catch it meanwhile? */
    fun refresh(c: Chain) {
        val code = c.last?.code?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            val n = try { TogetherApi.getCatch(code) } catch (e: CancellationException) { throw e } catch (e: Throwable) { return@launch }
            val i = chains.indexOfFirst { it.id == c.id }; if (i < 0 || n.kids.size == chains[i].kids.size && n.kids.map { it.ended } == chains[i].kids.map { it.ended }) return@launch
            val next = chains[i].with(kids = n.kids); chains[i] = next; if (chain?.id == c.id) chain = next; store()
        }
    }
    fun refreshAll() { chains.filter { it.last?.code?.isNotBlank() == true }.take(12).forEach { refresh(it) } }

    fun report() { val code = chain?.last?.code?.takeIf { it.isNotBlank() } ?: return; work("Reporting") { TogetherApi.report("catch", code); chain?.let { remove(it) }; chain = null; step = Step.HOME } }

    /** All clips in one film, with names and cities, and the numbers at the end. */
    fun makeFilm() {
        val c = chain ?: return; step = Step.FILM; film = null; saved = false
        work("Making your film") {
            val app = getApplication<Application>(); val need = c.clips.filter { !box.clip(it.file).exists() && it.url.isNotBlank() }
            need.forEachIndexed { i, k -> TogetherApi.download(k.url, box.clip(k.file)) { p -> percent = (i * 100 + p) / need.size / 3 } }
            val files = c.clips.map { box.clip(it.file) }.filter { it.exists() }; check(files.isNotEmpty())
            val dir = File(app.cacheDir, "wish").apply { mkdirs() }; dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
            val out = File(dir, "ClipVerse-catch-${System.currentTimeMillis()}.mp4"); val card = withContext(Dispatchers.Default) { CatchCard.draw(app, c, !ProAccess.isPaidPro) }; val base = if (need.isEmpty()) 0 else 33
            FilmJoin.make(app, files, card, 2600, out) { p -> percent = base + p * (100 - base) / 100 }
            film = out; me.films = me.films + 1
        }
    }
    suspend fun save(): Boolean {
        val f = film ?: return false
        saved = try { ExportManager(getApplication<Application>()).saveToGallery(f) != null } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Catch", "save", e); false }; return saved
    }
    fun filmWords(): String { val c = chain ?: return ""; return "${c.thing.emoji} ${c.thing.said.replaceFirstChar { it.uppercase() }} went through ${c.clips.size} videos! Throw something at your friends, free in ClipVerse:\n${com.clipverse.app.core.util.ShareLinks.BASE}/c" }

    /** a small picture out of the middle of a clip */
    suspend fun still(c: Clip): Bitmap? = withContext(Dispatchers.IO) {
        val f = box.clip(c.file); if (!f.exists()) null else runCatching { val r = MediaMetadataRetriever(); try { r.setDataSource(f.path); r.getFrameAtTime(c.ms * 500, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { b -> Bitmap.createScaledBitmap(b, 180, 180 * b.height / b.width, true) } } finally { r.release() } }.getOrNull()
    }

    companion object { private const val KEEP = 14 }
}
