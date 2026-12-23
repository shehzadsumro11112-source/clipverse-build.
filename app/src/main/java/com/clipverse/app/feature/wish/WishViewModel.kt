package com.clipverse.app.feature.wish

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** What the person has chosen for the wish video, and the making of it. */
class WishViewModel(app: Application) : AndroidViewModel(app) {
    enum class Step { PICK, EDIT, MAKING, DONE }

    private val prefs = app.getSharedPreferences("wish", Context.MODE_PRIVATE)

    var step by mutableStateOf(Step.PICK)
    var design by mutableStateOf(WishDesigns.all.first { it.occasion == WishDesigns.occasions().first() })
        private set
    var to by mutableStateOf("")
        private set
    var from by mutableStateOf(prefs.getString("from", "").orEmpty())
        private set
    var lang by mutableStateOf(prefs.getString("lang", null)?.let { l -> WishLang.entries.firstOrNull { it.name == l } } ?: phoneLang())
        private set
    /** null = the first ready message of the occasion */
    var own by mutableStateOf<String?>(null)
    private var ownTune by mutableStateOf<WishTune?>(null)
    var photo by mutableStateOf<Bitmap?>(null)

    var progress by mutableIntStateOf(0)
        private set
    var file by mutableStateOf<File?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
    var saved by mutableStateOf(false)
    private var job: Job? = null

    /** the first wish video is free of ads: people should send it, not wait */
    val withAd: Boolean get() = !ProAccess.isPaidPro && prefs.getInt("made", 0) > 0

    val tune: WishTune get() = ownTune ?: design.tune
    val message: String get() = own ?: design.occasion.messages(lang).first()
    val year: Int = WishDesigns.year()

    private fun phoneLang() = when (Locale.getDefault().language) { "ur" -> WishLang.UR; "in", "id" -> WishLang.ID; "hi" -> WishLang.HI; else -> WishLang.EN }

    fun choose(d: WishDesign) {
        // a ready message of the old occasion does not fit the new one; the person's own words stay
        if (d.occasion != design.occasion && own != null && WishLang.entries.any { own in design.occasion.messages(it) }) own = null
        design = d
    }
    fun name(v: String) { to = v.take(26) }
    fun sender(v: String) { from = v.take(26); prefs.edit().putString("from", from.trim()).apply() }
    fun language(l: WishLang) {
        if (own != null) { val i = design.occasion.messages(lang).indexOf(own); if (i >= 0) own = design.occasion.messages(l)[i] }
        lang = l; prefs.edit().putString("lang", l.name).apply()
    }
    fun music(t: WishTune) { ownTune = t }

    fun input(forPreview: Boolean = true) = WishInput(
        design = design, to = to.trim().ifBlank { if (forPreview) design.sample else "" }, from = from.trim(), message = message.trim(), lang = lang,
        photo = photo, mark = !ProAccess.isPaidPro, year = year
    )

    fun make() {
        if (job?.isActive == true) return
        val app = getApplication<Application>()
        val inp = input(false); val music = tune
        step = Step.MAKING; progress = 0; problem = null; saved = false
        job = viewModelScope.launch {
            try {
                val dir = File(app.cacheDir, "wish").apply { mkdirs() }
                // the last videos stay a while: WhatsApp may still be reading one
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
                val out = File(dir, "ClipVerse-wish-${System.currentTimeMillis()}.mp4")
                WishExporter.make(app, inp, music, out) { p -> progress = p }
                file = out; step = Step.DONE
                prefs.edit().putInt("made", prefs.getInt("made", 0) + 1).apply()
                count("made", inp.design.id)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                Log.w("WishViewModel", "make", e)
                problem = "The video could not be made. Please close some other apps and try again."; step = Step.EDIT
            }
        }
    }

    /** a copy in the phone's gallery (Movies/ClipVerse) */
    suspend fun save(): Boolean {
        val f = file ?: return false
        saved = try { ExportManager(getApplication<Application>()).saveToGallery(f) != null } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("WishViewModel", "save", e); false }
        return saved
    }

    fun cancel() { job?.cancel(); job = null; if (step == Step.MAKING) step = Step.EDIT }

    /** the same video for the next friend: only the name (and the photo) is new */
    fun another() { to = ""; photo = null; file = null; step = Step.EDIT }

    fun link(): String = "${ShareLinks.BASE}/w/${design.id}"

    /** The text that goes with the video: greeting, invitation, link. */
    fun caption(): String {
        val hello = "${design.occasion.title(lang)} ${to.trim()}! ${design.occasion.emoji}"
        val more = when (lang) {
            WishLang.EN -> "Make one for your friend, it is free:"; WishLang.RU -> "Aap bhi apne dost ke liye muft banayein:"
            WishLang.UR -> "آپ بھی اپنے دوست کے لیے مفت بنائیں:"; WishLang.ID -> "Buat juga untuk temanmu, gratis:"; WishLang.HI -> "आप भी अपने दोस्त के लिए मुफ़्त बनाएँ:"
        }
        return "$hello\n\n$more\n${link()}"
    }

    /** Only counts: how many videos were made and shared with which design. No names, no account. */
    fun count(what: String, id: String = design.id) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val c = URL("${ShareLinks.BASE}/w/count?e=$what&d=$id").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 6000; c.requestMethod = "POST"; c.responseCode; c.disconnect()
            }
        }
    }
}
