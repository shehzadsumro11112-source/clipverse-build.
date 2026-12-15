@file:Suppress("DEPRECATION")

package com.clipverse.app.studio

import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.feature.editor.LONG_MAX_MS
import com.clipverse.app.feature.upload.UploadManager
import com.clipverse.app.R
import android.Manifest
import android.app.AlertDialog
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream

/* Project files, export, snapshot, scopes and voice over. */

/** Runs [action] now, or after the user grants [permission]. */
internal fun StudioActivity.withPermission(permission: String, action: () -> Unit) {
    if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) action()
    else {
        pendingAction = action
        requestPermissions(arrayOf(permission), 2)
    }
}

/** Android 9 and older need storage permission to write into the gallery. */
private fun StudioActivity.withStorage(action: () -> Unit) {
    if (Build.VERSION.SDK_INT >= 29) action()
    else withPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE, action)
}

// ---------- projects ----------

internal fun StudioActivity.showProjectName() {
    view<TextView>(R.id.projectName).text = if (projectName.isEmpty()) "PREMIUM PRO" else projectName
    showSequenceName()
}

internal fun StudioActivity.saveProject() {
    if (projectName.isEmpty()) saveProjectAs() else writeProject(projectName)
}

internal fun StudioActivity.saveProjectAs() {
    askName("Save project", if (projectName.isEmpty()) "My Project" else projectName) { writeProject(it) }
}

private fun StudioActivity.writeProject(name: String) {
    try {
        ProjectStore.save(this, name, project)
        projectName = name
        showProjectName()
        toast("Saved: $name")
    } catch (e: Exception) {
        message("Save", "Could not save: " + e.message)
    }
}

internal fun StudioActivity.openProject() {
    val names = ProjectStore.list(this)
    if (names.isEmpty()) {
        toast("No saved projects yet")
        return
    }
    AlertDialog.Builder(this)
        .setTitle("Open project")
        .setItems(names.toTypedArray()) { _: DialogInterface, which: Int -> loadProject(names[which]) }
        .setNegativeButton("Cancel", null)
        .show()
}

internal fun StudioActivity.loadProject(name: String) {
    stopAll()
    player.releaseDecoders()
    recorder.releaseDecoders()
    try {
        ProjectStore.open(this, name, project)
    } catch (e: Exception) {
        message("Open", "This project file could not be read.")
        return
    }
    projectName = name
    showProjectName()
    thumbs.clear()
    playerAsset = null
    timeline.selectedId = -1
    timeline.playhead = 0f
    showBin(VIDEO)
    val first = project.assets.firstOrNull()
    if (first != null) select(first)
    changed()
    var missing = 0
    for (asset in project.assets) {
        prepareAudio(asset)
        val uri = asset.uri ?: continue
        val there = try {
            if (uri.startsWith("pcm:")) File(uri.substring(4)).exists()
            else contentResolver.openInputStream(Uri.parse(uri))?.use { true } ?: false
        } catch (e: Exception) {
            false
        }
        if (!there) {
            missing++
            continue
        }
        background.execute {
            val picture = makeThumb(asset.type, uri) ?: return@execute
            runOnUiThread {
                thumbs[asset.id] = picture
                showBin(asset.type)
            }
        }
    }
    if (missing > 0) message("Open", "$missing media file(s) are no longer on this phone.")
}

internal fun StudioActivity.confirmNew() {
    AlertDialog.Builder(this)
        .setTitle("New Project")
        .setMessage("Clear the timeline?")
        .setPositiveButton("Clear") { _: DialogInterface, _: Int ->
            stopAll()
            project.reset()
            // System Settings › Project Preset
            StudioPrefs.newAspect(this).let { if (it > 0f) project.aspect = it }
            project.fps = StudioPrefs.newFps(this)
            refreshPlayer()
            projectName = ""
            showProjectName()
            timeline.selectedId = -1
            timeline.playhead = 0f
            changed()
        }
        .setNegativeButton("Cancel", null)
        .show()
}

// ---------- export ----------

internal fun StudioActivity.export() {
    if (project.clips.isEmpty()) {
        toast("The timeline is empty")
        return
    }
    stopAll()
    val from = if (project.inPoint >= 0f) project.inPoint else 0f
    val to = Math.min(project.length(), if (project.outPoint >= 0f) project.outPoint else project.length())
    if ((project.inPoint >= 0f || project.outPoint >= 0f) && to - from > 0.1f) {
        AlertDialog.Builder(this)
            .setTitle("Export which part?")
            .setItems(arrayOf("In to Out", "Whole timeline")) { _: DialogInterface, which: Int ->
                if (which == 0) chooseFormat(from, to) else chooseFormat(0f, project.length())
            }
            .show()
    } else chooseFormat(0f, project.length())
}

internal fun StudioActivity.needPro() {
    message("Go Pro", "This is a Go Pro feature. Free: 720p with the ClipVerse mark, posted to My World.")
}

private fun StudioActivity.chooseFormat(from: Float, to: Float) {
    val pro = ProAccess.isPro
    val a = project.aspect
    val sizes = arrayOf(frameSize(a, 720), frameSize(a, 1080), frameSize(a, 1440, 2560), frameSize(a, 2160), intArrayOf(0, 0), frameSize(a, 480))
    // say before the export starts when the phone's encoders do not list a size
    fun label(name: String, size: IntArray) =
        if (!pro) "\uD83D\uDD12 $name  •  Go Pro"
        else if (encodersList(size[0], size[1])) "$name  •  MP4" else "$name  •  not supported by this phone"
    val options = arrayOf("\u2B50 Social media presets (YouTube, TikTok, Reels…)", "720p HD  •  MP4", label("1080p Full HD", sizes[1]),
        label("2K 1440p", sizes[2]), label("4K 2160p", sizes[3]),
        if (pro) "Audio only  •  WAV" else "\uD83D\uDD12 Audio only  •  Go Pro",
        if (pro) "GIF  •  first 15 s, no sound" else "\uD83D\uDD12 GIF  •  Go Pro")
    AlertDialog.Builder(this)
        .setTitle(if (pro) "Export — no watermark" else "Export")
        .setItems(options) { _: DialogInterface, item: Int ->
            if (item == 0) {
                socialPresets(from, to)
                return@setItems
            }
            val which = item - 1
            if (which > 0 && !pro) needPro()
            else if (which == 4) withStorage { startExport(sizes[which], from, to, true) }
            else if (which == 5) withStorage { startExport(sizes[which], from, Math.min(to, from + 15f), false, gif = true) }
            else chooseTarget(sizes[which], from, to)
        }
        .setNegativeButton("Cancel", null)
        .show()
}

internal fun StudioActivity.chooseTarget(size: IntArray, from: Float, to: Float) {
    val pro = ProAccess.isPro
    val options = arrayOf("\uD83C\uDF0D  Post to My World",
        if (pro) "\uD83D\uDCBE  Save to gallery" else "\uD83D\uDD12 Save to gallery  •  Go Pro")
    AlertDialog.Builder(this)
        .setTitle("Then")
        .setItems(options) { _: DialogInterface, which: Int ->
            if (which == 0) {
                if (UploadManager.busy) message("Post", "Another video is still uploading. Try again when it is done.")
                else if ((to - from) * 1000f > LONG_MAX_MS) message("Post",
                    "My World takes videos up to " + LONG_MAX_MS / 60000 + " minutes. Set In and Out around a shorter part.")
                else startExport(size, from, to, false, true)
            } else if (!pro) needPro()
            else withStorage { startExport(size, from, to, false) }
        }
        .setNegativeButton("Cancel", null)
        .show()
}

private fun StudioActivity.startExport(size: IntArray, from: Float, to: Float, audioOnly: Boolean, post: Boolean = false, gif: Boolean = false) {
    // a video for My World is written inside the app instead of the gallery
    val postFile: File? = if (gif) File(studioCache(this), "gif_" + stamp() + ".mp4") else if (!post) null else {
        val folder = File(filesDir, "studio/post")
        folder.listFiles()?.forEach { it.delete() }
        folder.mkdirs()
        File(folder, "post_" + stamp() + ".mp4")
    }
    player.releaseDecoders()
    recorder.releaseDecoders()
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(24), dp(12), dp(24), dp(4))
    val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
    bar.max = 100
    val status = TextView(this)
    status.text = "Starting…"
    status.textSize = 12f
    box.addView(bar)
    box.addView(status)
    val dialog = AlertDialog.Builder(this)
        .setTitle(if (audioOnly) "Exporting audio…" else if (gif) "Making the GIF video…" else "Exporting " + Math.min(size[0], size[1]) + "p…")
        .setView(box)
        .setNegativeButton("Cancel", null)
        .create()
    dialog.setCancelable(false)
    dialog.show()

    // exports always use the original files, never the proxies
    val job = Exporter(applicationContext, project.scene(false), size[0], size[1],
        { percent, text ->
            handler.post {
                bar.progress = percent
                status.text = "$percent%  •  $text"
            }
        },
        { error ->
            handler.post {
                val exportedAs = exporter?.made ?: ""
                exporter = null
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (!isDestroyed) {
                    dialog.dismiss()
                    if (error == null && gif && postFile != null) makeGif(postFile)
                    else if (error == null && postFile != null) {
                        // the app opens its post screen with this video
                        UploadManager.reset()
                        StudioBridge.post = postFile.absolutePath
                        finish()
                    } else if (error == null) message("Export complete",
                        "Saved to " + (if (audioOnly) "Music" else "Gallery → Movies") + " / ClipVerse" +
                                (if (audioOnly) "" else "\n" + exportedAs))
                    else message("Export", error)
                    refreshPlayer()
                    refreshRecorder()
                }
            }
        }, from, to, audioOnly, postFile, !ProAccess.isPro, project.fps,
        preferHevc = StudioPrefs.hevc(this) && !post && !gif)
    exporter = job
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
        job.cancelled = true
        status.text = "Cancelling…"
    }
    job.start()
}

// ---------- snapshot and scopes ----------

internal fun StudioActivity.snapshot() {
    if (!ProAccess.isPro) {
        needPro()
        return
    }
    if (project.clips.isEmpty()) {
        toast("The timeline is empty")
        return
    }
    withStorage {
        stopAll()
        val time = Math.max(0f, Math.min(timeline.playhead, project.length() - 0.02f))
        recorder.grab(project.scene(false), time, 1920) { picture ->
            if (picture == null) toast("Could not make the snapshot")
            else savePicture(picture)
        }
    }
}

private fun StudioActivity.savePicture(picture: Bitmap) {
    try {
        val file = File(studioCache(this), "snapshot.jpg")
        FileOutputStream(file).use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        saveMedia(this, file, "ClipVerse_" + stamp() + ".jpg", "image/jpeg", PHOTO)
        file.delete()
        toast("Snapshot saved to Pictures / ClipVerse")
    } catch (e: Exception) {
        message("Snapshot", "Could not save: " + e.message)
    }
}

internal fun StudioActivity.scopes() {
    stopAll()
    val time = Math.max(0f, Math.min(timeline.playhead, project.length() - 0.02f))
    recorder.grab(project.scene(), time, 320) { picture ->
        if (picture == null) toast("Could not read the picture")
        else if (!isDestroyed) {
            val box = LinearLayout(this)
            box.addView(ScopeView(this, picture), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(200)))
            AlertDialog.Builder(this).setTitle("Video scopes").setView(box).setPositiveButton("Close", null).show()
        }
    }
}

// ---------- voice over ----------

internal fun StudioActivity.voiceOver() {
    withPermission(Manifest.permission.RECORD_AUDIO) { recordVoice() }
}

private fun StudioActivity.recordVoice() {
    if (voice != null) return
    if ((A1 until TRACKS).all { project.locked[it] }) {
        toast("All audio tracks are locked")
        return
    }
    stopAll()
    val folder = File(filesDir, "studio/voice")
    folder.mkdirs()
    val file = File(folder, "voice_" + System.currentTimeMillis() + ".raw")
    val recorderOfVoice = VoiceRecorder(file)
    if (!recorderOfVoice.start()) {
        message("Voice over", "The microphone could not be opened.")
        return
    }
    voice = recorderOfVoice
    val startAt = timeline.playhead
    val label = TextView(this)
    label.textSize = 22f
    label.setPadding(dp(24), dp(16), dp(24), dp(16))
    val dialog = AlertDialog.Builder(this)
        .setTitle("● Recording voice over")
        .setView(label)
        .setPositiveButton("Stop", null)
        .create()
    dialog.setCancelable(false)
    dialog.show()
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    val clock = object : Runnable {
        override fun run() {
            if (voice !== recorderOfVoice) return
            label.text = timecode(recorderOfVoice.frames.toFloat() / SAMPLE_RATE)
            handler.postDelayed(this, 100)
        }
    }
    handler.post(clock)

    stopVoice = {
        stopVoice = null
        voice = null
        val length = recorderOfVoice.stop()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog.dismiss()
        if (length < MIN_CLIP) {
            file.delete()
            toast("Recording was too short")
        } else {
            val asset = project.addAsset("Voice_" + stamp() + ".wav", AUDIO, length, 8)
            asset.uri = "pcm:" + file.absolutePath
            prepareAudio(asset)
            project.remember()
            // A2 first, then A1, A3, A4 if it is busy here
            val free = intArrayOf(A1 + 1, A1, A1 + 2, A1 + 3).filter { !project.locked[it] }
            val track = free.firstOrNull { project.freeStart(it, startAt, length) == startAt } ?: free[0]
            val clip = project.add(asset, track, startAt)
            timeline.selectedId = clip.id
            showBin(AUDIO)
            select(asset)
            changed()
            toast("Voice added to " + TRACK_NAMES[clip.track])
        }
    }
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { stopVoice?.invoke() }
}
