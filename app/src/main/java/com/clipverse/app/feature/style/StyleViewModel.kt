package com.clipverse.app.feature.style

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.wish.WishExporter
import com.clipverse.app.feature.wish.WishPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the user has chosen for a style video, and the making of it. The photos never leave the phone. */
class StyleViewModel(app: Application) : AndroidViewModel(app) {
    enum class Step { PICK, EDIT, MAKING, DONE }
    private val prefs = app.getSharedPreferences("style", Context.MODE_PRIVATE)

    var step by mutableStateOf(Step.PICK)
    var kind by mutableStateOf(StyleKind.MEHNDI); private set
    var palette by mutableIntStateOf(0)
    var tune by mutableStateOf(StyleKind.MEHNDI.tune)
    var title by mutableStateOf(StyleKind.MEHNDI.title); private set
    var last by mutableStateOf(StyleKind.MEHNDI.last); private set
    var by by mutableStateOf(prefs.getString("by", "").orEmpty()); private set
    var time by mutableStateOf(""); private set
    var serves by mutableStateOf(""); private set
    var ingredients by mutableStateOf(""); private set
    var photos by mutableStateOf<List<StylePhoto>>(emptyList()); private set
    var loading by mutableStateOf(false); private set

    var progress by mutableIntStateOf(0); private set
    var file by mutableStateOf<File?>(null); private set
    var problem by mutableStateOf<String?>(null)
    var saved by mutableStateOf(false)
    private var job: Job? = null
    private var nextId = 1L

    val withAd: Boolean get() = !ProAccess.isPaidPro && prefs.getInt("made", 0) > 0
    /** photos that are used now: Before & After needs pairs */
    val enough: Boolean get() = photos.size >= kind.min
    val odd: Boolean get() = kind == StyleKind.GLOW && photos.size % 2 == 1

    fun choose(k: StyleKind) {
        if (k != kind) {
            if (title == kind.title) title = k.title; if (last == kind.last) last = k.last
            if (tune == kind.tune) tune = k.tune
            palette = 0; kind = k; if (photos.size > k.max) photos = photos.take(k.max)
        }
        step = Step.EDIT
    }
    fun setTitleText(v: String) { title = v.take(34) }
    fun setLastText(v: String) { last = v.take(46) }
    fun setByText(v: String) { by = v.take(26); prefs.edit().putString("by", by.trim()).apply() }
    fun setTimeText(v: String) { time = v.take(12) }
    fun setServesText(v: String) { serves = v.take(12) }
    fun setIngredientsText(v: String) { ingredients = v.take(600) }

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>(); loading = true
        viewModelScope.launch {
            val bad = ArrayList<Uri>()
            for (u in uris.take(kind.max - photos.size)) {
                val b = withContext(Dispatchers.IO) { WishPhoto.read(app, u, 1280) }
                if (b == null) bad += u else if (photos.size < kind.max) photos = photos + StylePhoto(nextId++, b)
            }
            loading = false; problem = if (bad.isNotEmpty()) "Some photos could not be opened." else null
        }
    }
    fun remove(id: Long) { photos = photos.filter { it.id != id } }
    fun move(id: Long, by: Int) { val i = photos.indexOfFirst { it.id == id }; val j = i + by; if (i >= 0 && j in photos.indices) photos = photos.toMutableList().also { val x = it.removeAt(i); it.add(j, x) } }
    fun write(id: Long, text: String) { photos = photos.map { if (it.id == id) it.with(text.replace('\n', ' ').take(90)) else it } }

    /** The preview shows drawn examples as long as there are too few photos. */
    fun input(forPreview: Boolean = true): StyleInput {
        val own = if (kind == StyleKind.GLOW) photos.take(photos.size / 2 * 2) else photos
        val shown = if (forPreview && own.size < kind.min) StyleSamples.of(kind) else own
        val list = ingredients.lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }.take(12)
        return StyleInput(kind, palette, title.trim(), last.trim(), by.trim(), time.trim(), serves.trim(), list, shown, !ProAccess.isPaidPro)
    }

    fun make() {
        if (job?.isActive == true || !enough) return
        val app = getApplication<Application>(); val inp = input(false); val music = tune
        step = Step.MAKING; progress = 0; problem = null; saved = false
        job = viewModelScope.launch {
            try {
                val dir = File(app.cacheDir, "wish").apply { mkdirs() }
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
                val out = File(dir, "ClipVerse-style-${System.currentTimeMillis()}.mp4"); val seconds = StylePlan(inp).total
                WishExporter.movie(app, seconds, { d -> StyleSound.cut(app, music, seconds, d) }, out, { w -> StyleRenderer(app, inp, w).let { WishExporter.Artist(it::draw, it::release) } }) { p -> progress = p }
                file = out; step = Step.DONE; prefs.edit().putInt("made", prefs.getInt("made", 0) + 1).apply()
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                Log.w("StyleViewModel", "make", e); problem = "The video could not be made. Please close some other apps and try again."; step = Step.EDIT
            }
        }
    }
    suspend fun save(): Boolean {
        val f = file ?: return false
        saved = try { ExportManager(getApplication<Application>()).saveToGallery(f) != null } catch (e: CancellationException) { throw e } catch (e: Throwable) { false }
        return saved
    }
    fun cancel() { job?.cancel(); job = null; if (step == Step.MAKING) step = Step.EDIT }
    fun fresh() { photos = emptyList(); file = null; step = Step.PICK }
}
