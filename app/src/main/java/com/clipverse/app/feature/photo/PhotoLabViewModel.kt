package com.clipverse.app.feature.photo

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.feature.glam.GlamSettings
import com.clipverse.app.feature.glam.PhotoFilter
import com.clipverse.app.feature.wish.WishPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A photo from the camera (without effects) and what was chosen for it: Photo filters takes it when it opens. */
object PhotoDoor { var photo: Bitmap? = null; var settings: GlamSettings? = null }

/** One photo and its filter. The photo stays on the phone; every filter is drawn on the original, never on top of another one. */
class PhotoLabViewModel(app: Application) : AndroidViewModel(app) {
    var photo by mutableStateOf<Bitmap?>(null); private set
    var shown by mutableStateOf<Bitmap?>(null); private set
    var settings by mutableStateOf(GlamSettings(smooth = 0f)); private set
    /** faces in the photo, -1 = still looking */
    var faces by mutableIntStateOf(-1); private set
    var opening by mutableStateOf(false); private set
    var saving by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null)
    /** the settings that were saved last: the same photo is not saved twice */
    private var savedAs by mutableStateOf<GlamSettings?>(null)
    val saved: Boolean get() = savedAs == settings && photo != null
    var fromCamera by mutableStateOf(false); private set

    private var lab: PhotoFilter? = null
    private var drawing: Job? = null

    /** what the camera left at the door; true = there was something */
    fun fromDoor(): Boolean {
        val b = PhotoDoor.photo ?: return false; val s = PhotoDoor.settings; PhotoDoor.photo = null; PhotoDoor.settings = null
        fromCamera = true; take(b, s ?: GlamSettings(smooth = 0f)); return true
    }

    fun open(uri: Uri?) {
        if (uri == null) return
        opening = true; problem = null
        viewModelScope.launch {
            val b = withContext(Dispatchers.IO) { WishPhoto.read(getApplication(), uri, PhotoFilter.MAX) }
            opening = false; fromCamera = false
            if (b == null) problem = "This photo could not be opened." else take(b, if (settings.plain) GlamSettings(smooth = GlamSettings.SMOOTH, filterId = "porcelain") else settings)
        }
    }

    private fun take(b: Bitmap, s: GlamSettings) {
        drawing?.cancel(); lab?.close(); val l = PhotoFilter(getApplication(), b); lab = l
        photo = l.photo; shown = null; settings = s; faces = -1; savedAs = null; problem = null
        drawing = viewModelScope.launch {
            faces = try { l.findFaces() } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("PhotoLab", "faces", e); 0 }
            // only the newest choice is drawn while a slider moves
            snapshotFlow { settings }.conflate().collect { x ->
                try { shown = l.draw(x, PREVIEW) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("PhotoLab", "draw", e); problem = "Filters do not work on this phone."; shown = l.photo }
            }
        }
    }

    fun change(s: GlamSettings) { settings = s }
    fun choose(id: String) {
        val s = settings
        settings = if (id == "none" && s.look.empty && s.jewel.empty) GlamSettings(smooth = 0f) else s.copy(filterId = id, smooth = if (s.smooth <= 0f && s.filter.none) GlamSettings.SMOOTH else s.smooth)
    }

    /** the finished photo in full size */
    private suspend fun finished(): Bitmap? = try { lab?.draw(settings) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("PhotoLab", "full size", e); shown }

    /** for a photo effect: big enough for a video */
    suspend fun forVideo(): Bitmap? = try { lab?.draw(settings, 1440) } catch (e: CancellationException) { throw e } catch (e: Throwable) { shown }

    suspend fun save(): Boolean {
        if (saving) return false; saving = true; val s = settings
        try {
            val b = finished() ?: return false
            val ok = withContext(Dispatchers.IO) { runCatching { store(b) }.onFailure { Log.w("PhotoLab", "save", it) }.getOrDefault(false) }
            if (ok) savedAs = s; return ok
        } finally { saving = false }
    }

    private fun store(b: Bitmap): Boolean {
        val app = getApplication<Application>(); val name = "ClipVerse_${System.currentTimeMillis()}.jpg"
        if (Build.VERSION.SDK_INT < 29) { val dir = app.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return false; File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }; return true }
        val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg"); put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ClipVerse"); put(MediaStore.Images.Media.IS_PENDING, 1) }
        val u = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        app.contentResolver.openOutputStream(u)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        v.clear(); v.put(MediaStore.Images.Media.IS_PENDING, 0); app.contentResolver.update(u, v, null, null); return true
    }

    /** a file that can be sent to another app */
    suspend fun file(): File? {
        val b = finished() ?: return null; val app = getApplication<Application>()
        return withContext(Dispatchers.IO) { runCatching {
            val dir = File(app.cacheDir, "wish").apply { mkdirs() }; dir.listFiles { f -> f.name.endsWith(".jpg") }?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() }
            File(dir, "ClipVerse-photo-${System.currentTimeMillis()}.jpg").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) } }
        }.getOrNull() }
    }

    override fun onCleared() { lab?.close() }

    private companion object { const val PREVIEW = 1440 }
}
