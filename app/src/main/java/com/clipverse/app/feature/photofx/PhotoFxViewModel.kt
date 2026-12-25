package com.clipverse.app.feature.photofx

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.feature.glam.GlamSettings
import com.clipverse.app.feature.glam.PhotoFilter
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.style.StylePhoto
import com.clipverse.app.feature.style.StyleSound
import com.clipverse.app.feature.style.StyleTune
import com.clipverse.app.feature.wish.WishExporter
import com.clipverse.app.feature.wish.WishPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the user has chosen for a photo effect, and the making of it. The photos never leave the phone. */
class PhotoFxViewModel(app: Application) : AndroidViewModel(app) {
    enum class Step { EDIT, MAKING, DONE }
    private val prefs = app.getSharedPreferences("photofx", Context.MODE_PRIVATE)

    var step by mutableStateOf(Step.EDIT)
    var kind by mutableStateOf(PhotoFxKind.ROSES); private set
    var tune by mutableStateOf(PhotoFxKind.ROSES.tune); private set
    /** the photos as they are shown: with the filter, when one is chosen */
    var photos by mutableStateOf<List<StylePhoto>>(emptyList()); private set
    var filter by mutableStateOf("none"); private set
    var loading by mutableStateOf(false); private set
    var progress by mutableIntStateOf(0); private set
    var file by mutableStateOf<File?>(null); private set
    var problem by mutableStateOf<String?>(null)
    var saved by mutableStateOf(false)
    private var plain: List<StylePhoto> = emptyList()
    private var job: Job? = null; private var filtering: Job? = null
    private var nextId = 1L; private var ownTune = false

    val withAd: Boolean get() = !ProAccess.isPaidPro && prefs.getInt("made", 0) > 0

    fun choose(k: PhotoFxKind) { kind = k; if (!ownTune) tune = k.tune }
    fun music(t: StyleTune) { tune = t; ownTune = true }

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>(); loading = true
        viewModelScope.launch {
            var bad = 0; val new = ArrayList<StylePhoto>()
            for (u in uris.take(MAX - plain.size)) { val b = withContext(Dispatchers.IO) { WishPhoto.read(app, u, 1440) }; if (b == null) bad++ else new += StylePhoto(nextId++, b) }
            problem = if (bad > 0) "Some photos could not be opened." else null; take(plain + new)
        }
    }
    /** a photo that comes from the camera or from Photo filters */
    fun addBitmap(b: Bitmap) { if (plain.size < MAX) take(plain + StylePhoto(nextId++, b)) }
    /** the first photo without a filter, for the small pictures of the filter list */
    fun original(): Bitmap? = plain.firstOrNull()?.bitmap
    fun remove(id: Long) { plain = plain.filter { it.id != id }; photos = photos.filter { it.id != id } }
    /** the photo goes to the front: the video ends with the last one and begins with it */
    fun first(id: Long) { plain = front(plain, id); photos = front(photos, id) }
    private fun front(l: List<StylePhoto>, id: Long): List<StylePhoto> = l.sortedBy { if (it.id == id) 0 else 1 }

    private fun take(list: List<StylePhoto>) { plain = list.take(MAX); refresh() }
    fun choose(filterId: String) { if (filterId != filter) { filter = filterId; refresh() } }

    /** draws the filter on every photo (real treatment, with the faces found on each of them) */
    private fun refresh() {
        filtering?.cancel(); val id = filter; val list = plain
        if (id == "none" || list.isEmpty()) { photos = list; loading = false; return }
        loading = true
        // the new ones are seen at once, still without the filter
        val have = photos.associateBy { it.id }; photos = list.map { have[it.id] ?: it }
        filtering = viewModelScope.launch {
            for (p in list) {
                val b = withContext(Dispatchers.Default) {
                    val f = PhotoFilter(getApplication(), p.bitmap, 1440)
                    try { f.findFaces(); f.draw(GlamSettings(filterId = id, smooth = GlamSettings.SMOOTH), 1440) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("PhotoFx", "filter", e); null } finally { f.close() }
                }
                if (b != null) photos = photos.map { if (it.id == p.id) StylePhoto(p.id, b) else it }
            }
            loading = false
        }
    }

    fun input(ctx: Context): PhotoFxInput = PhotoFxInput(kind, photos.ifEmpty { PhotoFxSamples.get(ctx) }, !ProAccess.isPaidPro)

    fun make() {
        if (job?.isActive == true || photos.isEmpty()) return
        val app = getApplication<Application>(); val music = tune
        step = Step.MAKING; progress = 0; problem = null; saved = false
        job = viewModelScope.launch {
            try {
                filtering?.join()
                val inp = input(app); val dir = File(app.cacheDir, "wish").apply { mkdirs() }
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
                val out = File(dir, "ClipVerse-photo-${System.currentTimeMillis()}.mp4"); val seconds = PhotoFxPlan(inp).total
                WishExporter.movie(app, seconds, { d -> StyleSound.cut(app, music, seconds, d) }, out, { w -> PhotoFxRenderer(app, inp, w).let { WishExporter.Artist(it::draw, it::release) } }) { p -> progress = p }
                file = out; step = Step.DONE; prefs.edit().putInt("made", prefs.getInt("made", 0) + 1).apply()
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                Log.w("PhotoFxViewModel", "make", e); problem = "The video could not be made. Please close some other apps and try again."; step = Step.EDIT
            }
        }
    }
    suspend fun save(): Boolean {
        val f = file ?: return false
        saved = try { ExportManager(getApplication<Application>()).saveToGallery(f) != null } catch (e: CancellationException) { throw e } catch (e: Throwable) { false }
        return saved
    }
    fun cancel() { job?.cancel(); job = null; if (step == Step.MAKING) step = Step.EDIT }

    companion object { const val MAX = 8 }
}
