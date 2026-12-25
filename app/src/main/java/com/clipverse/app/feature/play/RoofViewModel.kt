package com.clipverse.app.feature.play

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import com.clipverse.app.core.util.ShareLinks
import com.clipverse.app.feature.proeditor.ExportManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Somebody at the table. [id] and [key] = the number on the server and the key to take the clip away again; blank = only on this phone. */
class Visitor(val file: String, val name: String, val place: String, val info: GuestInfo, val id: String = "", val key: String = "", val url: String = "") { val still: String get() = file.removeSuffix(".mp4") + ".webp" }

/** One room with its people. [code] = the link's code; [key] = the host's key. */
class House(val id: String, val room: Room, val words: String, val host: String, val people: List<Visitor>, val at: Long, val code: String = "", val key: String = "") {
    fun with(people: List<Visitor> = this.people, code: String = this.code, key: String = this.key, words: String = this.words, room: Room = this.room) = House(id, room, words, host, people, at, code, key)
    /** this phone opened the room (not a guest who came by a link) */
    val mine: Boolean get() = code.isBlank() || key.isNotBlank()
}

/** Where rooms are kept: clips and still pictures as files, everything else as one small JSON file. */
class RoofBox(private val dir: File) {
    private val list = File(dir, "houses.json"); private val clips = File(dir, "clips")
    fun clip(name: String) = File(clips.apply { mkdirs() }, name)
    fun load(): List<House> = runCatching { val a = JSONArray(list.readText()); (0 until a.length()).mapNotNull { i -> runCatching { read(a.getJSONObject(i)) }.getOrNull() } }.getOrDefault(emptyList())
    fun save(all: List<House>) {
        dir.mkdirs(); val a = JSONArray(); all.forEach { a.put(write(it)) }; val tmp = File(dir, "houses.tmp"); tmp.writeText(a.toString()); if (!tmp.renameTo(list)) { list.writeText(a.toString()); tmp.delete() }
        val used = all.flatMap { h -> h.people.flatMap { listOf(it.file, it.still) } }.toSet(); val old = System.currentTimeMillis() - 3600_000L; clips.listFiles()?.forEach { if (it.name !in used && it.lastModified() < old) it.delete() }
    }
    companion object {
        fun write(h: House): JSONObject = JSONObject().put("id", h.id).put("room", h.room.id).put("words", h.words).put("host", h.host).put("at", h.at).put("code", h.code).put("key", h.key)
            .put("people", JSONArray().apply { h.people.forEach { p -> put(JSONObject().put("file", p.file).put("name", p.name).put("place", p.place).put("info", p.info.json()).put("id", p.id).put("key", p.key).put("url", p.url)) } })
        fun read(j: JSONObject): House { val a = j.getJSONArray("people"); return House(j.getString("id"), Room.of(j.optString("room")), j.optString("words"), j.optString("host"), (0 until a.length()).mapNotNull { i -> val p = a.getJSONObject(i); GuestInfo.of(p.getJSONObject("info"))?.let { Visitor(p.getString("file"), p.optString("name"), p.optString("place"), it, p.optString("id"), p.optString("key"), p.optString("url")) } }, j.optLong("at"), j.optString("code"), j.optString("key")) }
    }
}

/** What goes on in One Roof: the room, the people, the link and the film. */
class RoofViewModel(app: Application) : AndroidViewModel(app) {
    enum class Step { HOME, HOUSE, CAMERA, FILM }

    private val me = PlayMe(app); private val box = RoofBox(File(app.filesDir, "roof"))
    var step by mutableStateOf(Step.HOME)
    var room by mutableStateOf(Room.entries.first()); private set
    var words by mutableStateOf(room.title); private set
    var name by mutableStateOf(me.name); private set
    var place by mutableStateOf(me.city); private set
    /** somebody else sits down in front of this phone */
    var other by mutableStateOf(false); private set
    var otherName by mutableStateOf(""); var otherPlace by mutableStateOf("")
    val houses = mutableStateListOf<House>()
    var house by mutableStateOf<House?>(null); private set
    var busy by mutableStateOf<String?>(null); private set
    var percent by mutableIntStateOf(-1); private set
    var problem by mutableStateOf<String?>(null)
    var film by mutableStateOf<File?>(null); private set
    var saved by mutableStateOf(false)
    /** still pictures by file name; a new number after every change so the page draws again */
    private val stills = HashMap<String, Bitmap>(); var drawn by mutableIntStateOf(0); private set
    private var job: Job? = null
    val withAd: Boolean get() = !ProAccess.isPaidPro && me.films > 0

    init { viewModelScope.launch { houses.addAll(withContext(Dispatchers.IO) { box.load() }) } }

    fun choose(r: Room) { if (words.isBlank() || Room.entries.any { it.title == words.trim() }) words = r.title; room = r }
    fun words(v: String) { words = v.take(40) }
    fun name(v: String) { name = v.take(22); me.name = name.trim() }
    fun place(v: String) { place = v.take(22); me.city = place.trim() }
    fun file(v: Visitor) = box.clip(v.file)
    fun newFile() = box.clip("m${System.currentTimeMillis()}.mp4")
    val sitter: String get() = if (other) otherName else name
    val sitterPlace: String get() = if (other) otherPlace else place

    /** a new room; the host sits down first */
    fun open() { house = House("h${System.currentTimeMillis()}", room, words.trim().ifBlank { room.title }, name.trim(), emptyList(), System.currentTimeMillis()); other = false; problem = null; step = Step.CAMERA }
    fun show(h: House) { house = h; problem = null; step = Step.HOUSE; load(h); refresh() }
    fun home() { job?.cancel(); busy = null; problem = null; house = null; film = null; step = Step.HOME }
    val full: Boolean get() = (house?.people?.size ?: 0) >= RoofPlan.MOST
    /** somebody sits down: this person, or another one in front of the same phone */
    fun sit(another: Boolean) { if (full) { problem = "The table is full: ${RoofPlan.MOST} people."; return }; other = another; if (another) { otherName = ""; otherPlace = place }; step = Step.CAMERA }

    fun still(v: Visitor): Bitmap? = stills[v.file]
    private fun load(h: House) { viewModelScope.launch { for (p in h.people) if (stills[p.file] == null) { val b = withContext(Dispatchers.IO) { runCatching { stillOf(p) }.getOrNull() }; if (b != null) { stills[p.file] = b; drawn++ } } } }
    private fun stillOf(p: Visitor): Bitmap? {
        val f = box.clip(p.still); if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { return it }
        val v = box.clip(p.file); if (!v.exists()) return null
        val r = MediaMetadataRetriever(); val b = try { r.setDataSource(v.path); r.getFrameAtTime((p.info.parts[0] + p.info.smile / 2) * 1000, MediaMetadataRetriever.OPTION_CLOSEST) } finally { r.release() } ?: return null
        return RoofScene.unpack(b).also { keep(it, f) }
    }
    private fun keep(b: Bitmap, f: File) { runCatching { f.outputStream().use { @Suppress("DEPRECATION") b.compress(Bitmap.CompressFormat.WEBP, 90, it) } } }

    /** Somebody was recorded and sits at the table now. */
    fun taken(file: File, info: GuestInfo, still: Bitmap?) {
        val h = house ?: return; val v = Visitor(file.name, sitter.trim().ifBlank { "Guest ${h.people.size + 1}" }, sitterPlace.trim(), info)
        if (still != null) { stills[file.name] = still; drawn++; viewModelScope.launch(Dispatchers.IO) { keep(still, box.clip(v.still)) } }
        val next = h.with(people = h.people + v); house = next; film = null; put(next); step = Step.HOUSE; load(next)
        if (next.code.isNotBlank()) work("Taking your seat") { up() }
    }
    private fun put(h: House) { val i = houses.indexOfFirst { it.id == h.id }; if (i >= 0) houses.removeAt(i); houses.add(0, h); while (houses.size > KEEP) houses.removeAt(houses.size - 1); store() }
    fun remove(h: House) { houses.removeAll { it.id == h.id }; store(); if (h.key.isNotBlank()) viewModelScope.launch { runCatching { TogetherApi.delete("roof", h.code, h.key) } } }
    private fun store() { val all = houses.toList(); viewModelScope.launch(Dispatchers.IO) { runCatching { box.save(all) }.onFailure { Log.w("Roof", "save", it) } } }

    /** may this phone take [v] away from the table? The host may, and everybody for oneself. */
    fun may(v: Visitor) = v.id.isBlank() || v.key.isNotBlank() || house?.key?.isNotBlank() == true
    fun stand(v: Visitor) {
        val h = house ?: return; val next = h.with(people = h.people.filter { it.file != v.file }); house = next; film = null; put(next)
        if (h.code.isNotBlank() && v.id.isNotBlank()) viewModelScope.launch { try { TogetherApi.removeGuest(h.code, v.id, v.key.ifBlank { h.key }) } catch (e: CancellationException) { throw e } catch (e: Throwable) { problem = e.message } }
    }
    fun rename(v: String) { val h = house ?: return; val next = h.with(words = v.take(40)); house = next; put(next) }

    private fun work(what: String, block: suspend () -> Unit) {
        job?.cancel(); busy = what; percent = -1; problem = null
        job = viewModelScope.launch { try { block() } catch (e: CancellationException) { throw e } catch (e: TogetherProblem) { problem = e.message } catch (e: Throwable) { Log.w("Roof", what, e); problem = "Something went wrong. Please try again." }; busy = null }
    }
    fun cancel() { job?.cancel(); job = null; busy = null }

    /** brings everybody who is only on this phone to the server */
    private suspend fun up() {
        var h = house ?: return; val open = h.people.count { it.id.isBlank() }; var done = 0
        for (i in h.people.indices) {
            val p = h.people[i]; if (p.id.isNotBlank()) continue
            val u = TogetherApi.upload(box.clip(p.file), "roof") { q -> percent = (done * 100 + q) / open }; val (id, key) = TogetherApi.addGuest(h.code, u, p.name, p.place, p.info.json()); done++
            h = (house ?: return).let { n -> n.with(people = n.people.map { if (it.file == p.file) Visitor(p.file, p.name, p.place, p.info, id, key) else it }) }; house = h; put(h)
        }
    }
    /** the link for the family */
    fun invite(onLink: (String) -> Unit) {
        val h = house ?: return
        work("Making the link") {
            if (h.code.isBlank()) { val (code, key) = TogetherApi.newRoof(h.room.id, h.words, h.host); val n = h.with(code = code, key = key); house = n; put(n) }
            up(); onLink(inviteWords())
        }
    }
    private fun inviteWords(): String { val h = house!!; return "${h.room.emoji} \"${h.words}\": ${if (h.host.isBlank()) "we" else h.host} saved you a seat at our table! Record 10 seconds wherever you are, ClipVerse seats the whole family in one room:\n${TogetherApi.link("r", h.code)}" }

    /** Opens a room by its link. */
    fun openCode(code: String) {
        houses.firstOrNull { it.code == code }?.let { show(it); return }
        house = null; step = Step.HOUSE; work("Opening the room") { val r = TogetherApi.getRoof(code); val h = House("s$code", Room.of(r.room), r.title, r.host, emptyList(), System.currentTimeMillis(), code); house = h; merge(r) }
    }
    /** new people from the server come to the table, people who left are gone */
    private suspend fun merge(r: RoofRoom) {
        val h = house?.takeIf { it.code == r.code } ?: return; val known = h.people.filter { it.id.isNotBlank() }.associateBy { it.id }
        val there = r.guests.mapNotNull { g -> known[g.id] ?: GuestInfo.of(g.info)?.let { Visitor("s${g.id}.mp4", g.name, g.place, it, g.id, "", g.url) } }
        val fresh = there.filter { !box.clip(it.file).exists() && it.url.isNotBlank() }; fresh.forEachIndexed { i, v -> TogetherApi.download(v.url, box.clip(v.file)) { p -> percent = (i * 100 + p) / fresh.size } }
        val now = house?.takeIf { it.code == r.code } ?: return; val next = now.with(people = there + now.people.filter { it.id.isBlank() }); house = next; put(next); load(next)
    }
    fun refresh() {
        val h = house ?: return; if (h.code.isBlank() || busy != null) return
        viewModelScope.launch { try { merge(TogetherApi.getRoof(h.code)) } catch (e: CancellationException) { throw e } catch (e: TogetherProblem) { if (e.code == 404) problem = e.message } catch (e: Throwable) { Log.w("Roof", "refresh", e) } }
    }
    fun report() { val h = house ?: return; if (h.code.isBlank()) return; work("Reporting") { TogetherApi.report("roof", h.code); houses.removeAll { it.id == h.id }; store(); house = null; step = Step.HOME } }

    fun makeFilm() {
        val h = house ?: return; step = Step.FILM; film = null; saved = false
        work("Seating everybody") {
            val app = getApplication<Application>(); val dir = File(app.cacheDir, "wish").apply { mkdirs() }; dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
            val guests = h.people.filter { box.clip(it.file).exists() }.take(RoofPlan.MOST).map { RoofFilm.Guest(box.clip(it.file), it.info, it.name, it.place) }; check(guests.isNotEmpty())
            val out = File(dir, "ClipVerse-roof-${System.currentTimeMillis()}.mp4"); RoofFilm.make(app, h.room, h.words, guests, !ProAccess.isPaidPro, out) { percent = it }; film = out; me.films = me.films + 1
        }
    }
    suspend fun save(): Boolean { val f = film ?: return false; saved = try { ExportManager(getApplication<Application>()).saveToGallery(f) != null } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Roof", "save", e); false }; return saved }
    fun filmWords(): String { val h = house ?: return ""; val c = h.people.map { it.place.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().size; return "${h.room.emoji} ${h.words}! ${h.people.size} of us${if (c > 1) " from $c places" else ""} at one table. Bring your family together, free in ClipVerse:\n${ShareLinks.BASE}/r" }

    companion object { private const val KEEP = 10 }
}
