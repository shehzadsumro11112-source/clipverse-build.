package com.clipverse.app.studio

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.clipverse.app.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* ClipVerse Studio Settings menu: System Settings, User Settings, Project Settings. Every item changes something real. */

/** Settings kept for every project (User Settings / System Settings). */
internal object StudioPrefs {
    private fun p(c: Context) = c.getSharedPreferences("studio_settings", Context.MODE_PRIVATE)
    fun still(c: Context) = p(c).getFloat("still", 4f)
    fun title(c: Context) = p(c).getFloat("title", 3f)
    fun autosaveMinutes(c: Context) = p(c).getInt("autosave", 0)
    fun timecode(c: Context) = p(c).getBoolean("timecode", true)
    fun snap(c: Context) = p(c).getBoolean("snap", true)
    fun ripple(c: Context) = p(c).getBoolean("ripple", false)
    fun safeArea(c: Context) = p(c).getBoolean("safe", false)
    fun newAspect(c: Context) = p(c).getFloat("newAspect", 0f)       // 0 = keep the last project's frame
    fun newFps(c: Context) = p(c).getInt("newFps", 30)
    fun linkSound(c: Context) = p(c).getBoolean("linkSound", true)
    fun hevc(c: Context) = p(c).getBoolean("hevc", false)
    fun set(c: Context, key: String, value: Any) {
        val e = p(c).edit()
        when (value) {
            is Float -> e.putFloat(key, value)
            is Int -> e.putInt(key, value)
            is Boolean -> e.putBoolean(key, value)
        }
        e.apply()
    }
}

internal val SETTINGS_MENU = arrayOf("System Settings…", "User Settings…", "Project Settings…")

internal fun StudioActivity.settingsMenu(index: Int) {
    when (index) {
        0 -> systemSettings()
        1 -> userSettings()
        else -> projectSettings()
    }
}

private val FPS_CHOICES = intArrayOf(24, 25, 30, 50, 60)
private fun seconds(v: Float) = String.format(java.util.Locale.US, "%.1f s", v)

// ---------- System Settings ----------

private fun StudioActivity.systemSettings() {
    list("System Settings", arrayOf(
        "Application › Project Preset (for New Project)",
        "Hardware › This phone's encoders (export sizes)",
        "Effects › Import Hollywood VFX (video)…",
        "Effects › My VFX Library",
        "Effects › Import LUT (.cube)…")) {
        when (it) {
            0 -> projectPreset()
            1 -> message("This phone's encoders", encoderReport())
            2 -> importVfx()
            3 -> vfxLibrary()
            else -> extraTool("Import LUT (.cube)…")
        }
    }
}

private fun StudioActivity.projectPreset() {
    val form = Form(this)
    var aspect = Math.max(0, ASPECTS.indexOfFirst { Math.abs(it - StudioPrefs.newAspect(this)) < 0.01f })
    var fps = Math.max(0, FPS_CHOICES.indexOf(StudioPrefs.newFps(this)))
    var keep = StudioPrefs.newAspect(this) == 0f
    form.label("New Project frame")
    form.choices(arrayOf("Same as now", "Choose"), if (keep) 0 else 1) { keep = it == 0 }
    form.choices(ASPECT_NAMES, aspect) { aspect = it }
    form.label("New Project frame rate")
    form.choices(FPS_CHOICES.map { "$it fps" }.toTypedArray(), fps) { fps = it }
    sheet("Project Preset", "Save", form) {
        StudioPrefs.set(this, "newAspect", if (keep) 0f else ASPECTS[aspect])
        StudioPrefs.set(this, "newFps", FPS_CHOICES[fps])
        toast("Used for the next New Project")
    }
}

// ---------- User Settings ----------

private fun StudioActivity.userSettings() {
    list("User Settings", arrayOf("Application › Timeline", "Source › Duration", "Preview › On-screen display",
        "Application › Project File (Auto Save)", "Application › Proxy Mode", "Export › Video codec")) {
        when (it) {
            0 -> timelineSettings()
            1 -> durationSettings()
            2 -> previewSettings()
            3 -> autoSaveSettings()
            4 -> proxySettings()
            else -> codecSettings()
        }
    }
}

private fun StudioActivity.timelineSettings() {
    val form = Form(this)
    var snap = timeline.snapping
    var ripple = timeline.ripple
    var link = StudioPrefs.linkSound(this)
    form.label("Snap to events (clip edges, playhead, markers)")
    form.choices(arrayOf("On", "Off"), if (snap) 0 else 1) { snap = it == 0 }
    form.label("Ripple mode (deleting / trimming pulls later clips)")
    form.choices(arrayOf("On", "Off"), if (ripple) 0 else 1) { ripple = it == 0 }
    form.label("A video's sound goes to its own A track, linked to the picture")
    form.choices(arrayOf("On", "Off"), if (link) 0 else 1) { link = it == 0 }
    sheet("Timeline", "OK", form) {
        StudioPrefs.set(this, "linkSound", link)
        applyModes(snap, ripple)
    }
}

private fun StudioActivity.durationSettings() {
    val form = Form(this)
    var still = StudioPrefs.still(this)
    var title = StudioPrefs.title(this)
    form.slider("Still image", 1f, 30f, still, { seconds(it) }) { still = Math.round(it * 2) / 2f }
    form.slider("Title", 1f, 30f, title, { seconds(it) }) { title = Math.round(it * 2) / 2f }
    sheet("Duration", "OK", form) {
        StudioPrefs.set(this, "still", still)
        StudioPrefs.set(this, "title", title)
        toast("New photos: " + seconds(still) + ", new titles: " + seconds(title))
    }
}

private fun StudioActivity.previewSettings() {
    val form = Form(this)
    var safe = recorder.safeArea
    var code = recorder.showTimecode
    form.label("Safe area guides (action 90%, title 80%)")
    form.choices(arrayOf("On", "Off"), if (safe) 0 else 1) { safe = it == 0 }
    form.label("Timecode on Player and Recorder")
    form.choices(arrayOf("On", "Off"), if (code) 0 else 1) { code = it == 0 }
    sheet("On-screen display", "OK", form) {
        StudioPrefs.set(this, "safe", safe)
        StudioPrefs.set(this, "timecode", code)
        applyPreviewPrefs()
    }
}

private fun StudioActivity.autoSaveSettings() {
    val minutes = intArrayOf(0, 1, 3, 5, 10)
    val form = Form(this)
    var pick = Math.max(0, minutes.indexOf(StudioPrefs.autosaveMinutes(this)))
    form.label("Auto save (the project is also saved when you leave the editor)")
    form.choices(arrayOf("Only on leave", "1 min", "3 min", "5 min", "10 min"), pick) { pick = it }
    sheet("Project File", "OK", form) {
        StudioPrefs.set(this, "autosave", minutes[pick])
        startAutosave()
        toast(if (minutes[pick] == 0) "Saved when you leave the editor" else "Auto save every ${minutes[pick]} min")
    }
}

private fun StudioActivity.proxySettings() {
    val form = Form(this)
    var on = project.useProxy
    form.label("Play small proxy files for smooth editing (export always uses the originals)")
    form.choices(arrayOf("On", "Off"), if (on) 0 else 1) { on = it == 0 }
    form.button("Create Proxy Files…") { createProxies() }
    sheet("Proxy Mode", "OK", form) {
        project.useProxy = on
        changed()
    }
}

private fun StudioActivity.codecSettings() {
    val form = Form(this)
    var hevc = StudioPrefs.hevc(this)
    val has = phoneHasHevc()
    form.label("H.264: plays everywhere.  H.265 (HEVC): about a quarter smaller file at the same quality; " +
        "plays on phones and new computers, some old players can't open it.")
    form.choices(arrayOf("H.264 (most compatible)", "H.265 (smaller file)"), if (hevc) 1 else 0) { hevc = it == 1 }
    form.label(if (has) "This phone can make H.265 videos." else "This phone has no H.265 encoder: videos stay H.264.")
    sheet("Export › Video codec", "OK", form) {
        StudioPrefs.set(this, "hevc", hevc)
        toast(if (hevc && has) "Exports use H.265 when the phone allows the size" else "Exports use H.264")
    }
}

/** True when the phone has an H.265 video encoder. */
internal fun phoneHasHevc(): Boolean = try {
    android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        info.isEncoder && info.supportedTypes.any { it.equals(HEVC, true) }
    }
} catch (e: Exception) {
    false
}

// ---------- Project Settings ----------

private fun StudioActivity.projectSettings() {
    val form = Form(this)
    var aspect = Math.max(0, ASPECTS.indexOfFirst { Math.abs(it - project.aspect) < 0.01f })
    var fps = Math.max(0, FPS_CHOICES.indexOf(project.fps))
    form.label("Frame")
    form.choices(ASPECT_NAMES, aspect) { aspect = it }
    form.label("Frame rate (export)")
    form.choices(FPS_CHOICES.map { "$it fps" }.toTypedArray(), fps) { fps = it }
    form.label("Audio: 44.1 kHz stereo AAC, 160 kbps (fixed)")
    sheet("Project Settings", "OK", form) {
        stopAll()
        project.remember()
        project.aspect = ASPECTS[aspect]
        project.fps = FPS_CHOICES[fps]
        refreshPlayer()
        changed()
        toast(ASPECT_NAMES[aspect] + ", " + project.fps + " fps")
    }
}

// ---------- Hollywood VFX from outside ----------

internal const val PICK_VFX = 17
private var vfxMode = 0

/** VFX videos (fire, sparks, explosions, smoke, light leaks…) downloaded from outside, laid over the video. */
internal fun StudioActivity.importVfx() {
    list("Import Hollywood VFX", arrayOf(
        "Black background (fire, sparks, flares, smoke) → Screen blend",
        "Green screen background (explosions, birds…) → Chroma key")) { mode ->
        vfxMode = mode
        stopAll()
        startActivityForResult(Intent(this, StudioPickerActivity::class.java), PICK_VFX)
    }
}

internal fun StudioActivity.vfxResult(resultCode: Int, data: Intent?) {
    if (resultCode != android.app.Activity.RESULT_OK || data == null) return
    @Suppress("DEPRECATION")
    val uris: List<Uri> = data.getParcelableArrayListExtra<Uri>(StudioPickerActivity.PICKED) ?: return
    if (uris.isNotEmpty()) addVfx(uris, vfxMode, timeline.playhead)
}

private fun vfxFolder(c: Context) = studioFolder(c, "vfx")

/** Copies the files into the VFX library (so they stay after the gallery copy is gone), then lays them over the video. */
internal fun StudioActivity.addVfx(uris: List<Uri>, mode: Int, at: Float) {
    val app = applicationContext
    busy("Hollywood VFX") { status ->
        val files = ArrayList<File>()
        for ((n, uri) in uris.withIndex()) {
            status("Copying effect ${n + 1} of ${uris.size}…")
            // a file address has no type of its own: go by its ending
            val type = contentResolver.getType(uri) ?: android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension((uri.lastPathSegment ?: "").substringAfterLast('.', "").lowercase()) ?: ""
            val ext = when {
                type == "image/gif" -> "gif"
                type.startsWith("image/") -> "png"
                else -> "mp4"
            }
            val file = File(vfxFolder(app), (if (mode == 0) "screen_" else "chroma_") + stamp() + "_$n.$ext")
            withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            }
            files.add(file)
        }
        placeVfx(files, at)
    }
}

/** Puts library effects at [at], one after another, full frame, with their blend or key. */
internal fun StudioActivity.placeVfx(files: List<File>, at: Float) {
    if (files.isEmpty()) return
    val file = files[0]
    val screen = file.name.startsWith("screen_")
    importFile(Uri.fromFile(file), "VFX " + file.name.substringAfter('_').substringBefore('_'), then = { asset ->
        val clip = if (asset == null) null else placeOnTop(asset, at)
        if (clip != null) {
            clip.scale = 1f
            if (screen) clip.blend = "Screen"
            else {
                clip.key = "Chroma"
                clip.keyColor = backgroundOf(file)
            }
            changed()
        }
        placeVfx(files.drop(1), clip?.end ?: at)
    })
}

/** The colour of the edges of the first picture: the green (or blue) to key out. */
internal fun backgroundOf(file: File): Int {
    var picture: android.graphics.Bitmap? = null
    if (file.name.endsWith(".png")) picture = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
    else {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            picture = r.getFrameAtTime(0)
        } catch (e: Exception) {
            // keep pure green
        } finally {
            r.release()
        }
    }
    val p = picture ?: return Color.GREEN
    var red = 0L
    var green = 0L
    var blue = 0L
    var n = 0
    for (i in 0 until 20) {
        for ((x, y) in listOf(Pair(i * (p.width - 1) / 19, 0), Pair(i * (p.width - 1) / 19, p.height - 1),
            Pair(0, i * (p.height - 1) / 19), Pair(p.width - 1, i * (p.height - 1) / 19))) {
            val c = p.getPixel(x, y)
            red += Color.red(c)
            green += Color.green(c)
            blue += Color.blue(c)
            n++
        }
    }
    return Color.rgb((red / n).toInt(), (green / n).toInt(), (blue / n).toInt())
}

internal fun StudioActivity.settingsVfxLibrary() = vfxLibrary()

private fun StudioActivity.vfxLibrary() {
    val files = (vfxFolder(this).listFiles() ?: emptyArray()).filter { it.isFile }.sortedByDescending { it.lastModified() }
    if (files.isEmpty()) {
        message("My VFX Library", "Empty. Use Import Hollywood VFX to add fire, sparks, explosions, smoke or light leak videos from your phone.")
        return
    }
    val names = files.map { (if (it.name.startsWith("screen_")) "✦ Screen  " else "▣ Chroma  ") + it.name.substringAfter('_') }
    list("My VFX Library (tap to add at the playhead)", names.toTypedArray()) { placeVfx(listOf(files[it]), timeline.playhead) }
}
