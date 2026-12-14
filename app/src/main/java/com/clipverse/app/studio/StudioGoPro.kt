package com.clipverse.app.studio

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.proeditor.GifMaker
import com.clipverse.app.feature.proeditor.MusicLibrary
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* Tools of the app's GoPro editor that Studio did not have yet. */

internal const val PICK_EXTRACT = 15
internal const val PICK_EXTRACT_SYSTEM = 16

// ---------- music from a gallery video ("Video se Audio nikalo") ----------

/** Opens the app's picker; the sound of each video picked goes to the Music Library and the timeline. */
internal fun StudioActivity.extractMusic() {
    stopAll()
    toast("Pick the video whose music you want")
    startActivityForResult(Intent(this, StudioPickerActivity::class.java), PICK_EXTRACT)
}

internal fun StudioActivity.extractResult(requestCode: Int, resultCode: Int, data: Intent?) {
    if (requestCode == PICK_EXTRACT && resultCode == StudioPickerActivity.USE_PHONE_PICKER) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = "video/*"
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(intent, PICK_EXTRACT_SYSTEM)
        } catch (e: Exception) {
            toast("No file picker found")
        }
        return
    }
    if (resultCode != android.app.Activity.RESULT_OK || data == null) return
    val uris = ArrayList<Uri>()
    if (requestCode == PICK_EXTRACT) {
        @Suppress("DEPRECATION")
        data.getParcelableArrayListExtra<Uri>(StudioPickerActivity.PICKED)?.let { uris.addAll(it) }
    } else {
        val many = data.clipData
        if (many != null) for (i in 0 until many.itemCount) uris.add(many.getItemAt(i).uri)
        else data.data?.let { uris.add(it) }
    }
    if (uris.isNotEmpty()) extractFrom(uris, timeline.playhead)
}

private fun StudioActivity.nameOf(uri: Uri): String {
    try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getString(0).substringBeforeLast('.')
        }
    } catch (e: Exception) {
        // a file address has no name column
    }
    return (uri.lastPathSegment ?: "Video").substringAfterLast('/').substringBeforeLast('.')
}

/** Takes the sound out of [uris] (photos are skipped) and lays it one after another on an audio track from [at]. */
internal fun StudioActivity.extractFrom(uris: List<Uri>, at: Float) {
    val app = applicationContext
    busy("Music from a Video") { status ->
        var place = at
        var last: Clip? = null
        var photos = 0
        val failed = ArrayList<String>()
        for ((n, uri) in uris.withIndex()) {
            if ((contentResolver.getType(uri) ?: "").startsWith("image/")) {
                photos++
                continue
            }
            val name = nameOf(uri)
            status("Taking the music out of \"$name\"" + (if (uris.size > 1) " (${n + 1} of ${uris.size})" else "") + "…")
            val safe = name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(40).ifEmpty { "Video" }
            // like the GoPro editor: the sound is kept in the Music Library, for other projects too
            val file = try {
                ExportManager(app).extractAudio(uri, safe + "_" + stamp())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (file == null || withContext(Dispatchers.IO) { MusicLibrary.durationOf(file) } <= 0L) {
                file?.delete()
                failed.add(name)
                continue
            }
            val copy = withContext(Dispatchers.IO) {
                val target = File(studioFolder(app, "music"), file.name)
                file.copyTo(target, true)
                target
            }
            val before = project.state()
            val clip = placeSound(copy, "♪ $name", place)
            project.remember(before)
            place = clip.end
            last = clip
        }
        last?.let { showAdded(it) }
        val notes = ArrayList<String>()
        if (last != null) notes.add("Music added to the timeline and saved in the Music Library.")
        if (failed.isNotEmpty()) notes.add("No sound could be taken out of: " + failed.joinToString() + " (the video may be silent).")
        if (photos > 0) notes.add("Photos have no sound; $photos skipped.")
        if (last == null || failed.isNotEmpty() || photos > 0) message("Music from a Video", notes.joinToString("\n\n"))
        else toast(notes[0])
    }
}

// ---------- export as GIF ----------

/** Turns the exported [video] into a GIF in Pictures / ClipVerse, as the GoPro editor does. */
internal fun StudioActivity.makeGif(video: File) {
    val app = applicationContext
    busy("GIF") { status ->
        val gif = File(studioCache(app), "clip_" + stamp() + ".gif")
        try {
            GifMaker.mp4ToGif(app, video, gif) { p -> status("Making the GIF… $p%") }
            GifMaker.saveToGallery(app, gif) ?: throw IllegalStateException("The GIF could not be saved.")
            message("GIF ready", "Saved to Pictures / ClipVerse (" + (gif.length() / 1024) + " KB)")
        } finally {
            gif.delete()
            video.delete()
        }
    }
}
