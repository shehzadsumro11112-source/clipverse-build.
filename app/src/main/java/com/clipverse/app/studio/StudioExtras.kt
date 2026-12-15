package com.clipverse.app.studio

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.clipverse.app.R
import com.clipverse.app.feature.proeditor.AiServer
import com.clipverse.app.feature.proeditor.AutoCut
import com.clipverse.app.feature.proeditor.AutoEnhance
import com.clipverse.app.feature.proeditor.BackgroundRemover
import com.clipverse.app.feature.proeditor.BeatDetector
import com.clipverse.app.feature.proeditor.ClipAnims
import com.clipverse.app.feature.proeditor.FxLibrary
import com.clipverse.app.feature.proeditor.GifApi
import com.clipverse.app.feature.proeditor.GifFrames
import com.clipverse.app.feature.proeditor.GlTransitions
import com.clipverse.app.feature.proeditor.ReverseVideo
import com.clipverse.app.feature.proeditor.SegmentCut
import com.clipverse.app.feature.proeditor.StockApi
import com.clipverse.app.feature.proeditor.editorTemplates
import com.clipverse.app.feature.proeditor.filterDefs
import com.clipverse.app.feature.proeditor.speedCurves
import com.clipverse.app.feature.proeditor.stickerEmojis
import com.clipverse.app.feature.proeditor.voiceFxNames
import com.clipverse.app.feature.proeditor.voiceFxPitch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* The remaining tools of the app's editor on the Studio timeline: looks, beauty, effects, stickers, GIF, stock,
   templates and the smart tools. Everything works on the real media; nothing here is a picture of a button. */

const val PICK_GIF = 11
const val PICK_LUT = 12

val EXTRA_MENU = arrayOf(
    "Filters…", "Import LUT (.cube)…", "Retouch…", "Auto Enhance", "Clip Effects…", "Clip Animations…",
    "GPU Transitions…", "Background Remove…", "Emoji Stickers…", "GIF from Phone…", "Search GIFs…",
    "Stock Video / Photo…", "Templates…", "AutoCut (Silence)", "Beat Sync…", "Reverse Clip", "Speed Curves…",
    "Smooth Slow-mo (AI)…", "Auto Reframe…", "Voice Effects…", "Duplicate Clip"
)

/** The film group of the Effects panel. */
internal fun StudioActivity.movieTapped(name: String) {
    val gpu = mapOf("Light Leak" to "LightLeak", "Lens Flare" to "LensFlareFx", "VHS" to "VHSPro", "Super 8" to "Super8")
    if (name == "Import Hollywood VFX…") {
        importVfx()
        return
    }
    if (name == "My VFX Library") {
        settingsVfxLibrary()
        return
    }
    val clip = selectedVideoClip() ?: return
    if (project.asset(clip.assetId) == null) {
        toast("Select a video or photo clip, not a title")
        return
    }
    val id = gpu[name]
    when {
        name == "Movie Filters…" -> list("Movie Filters", MOVIE_LOOKS) { i ->
            project.remember()
            clip.grade = MOVIE_LOOKS[i]
            clip.gradeAmount = 1f
            done(clip, MOVIE_LOOKS[i] + " applied")
            filterStrength(clip)
        }
        id != null -> {
            project.remember()
            clip.fxLib = id
            clip.fxLibAmount = 1f
            done(clip, "$name applied")
        }
        name == "Double Exposure" -> {
            project.remember()
            clip.blend = "Screen"
            clip.opacity = 0.85f
            done(clip, "Double Exposure: it mixes with the video on the layer below")
        }
        name == "Clear Movie Effects" -> {
            project.remember()
            clip.grade = ""
            clip.fx = "None"
            clip.fxLib = ""
            clip.blend = "Normal"
            clip.opacity = 1f
            done(clip, "Movie effects removed")
        }
        else -> fxDialog(clip, name)
    }
}

internal fun StudioActivity.extraMenu(index: Int) = extraTool(EXTRA_MENU[index])

internal fun StudioActivity.extraTool(name: String) {
    when (name) {
        "Filters…" -> filterPicker()
        "Import LUT (.cube)…" -> pickFile(PICK_LUT, "*/*")
        "Retouch…" -> retouchDialog()
        "Auto Enhance" -> autoEnhance()
        "Clip Effects…" -> clipFxPicker()
        "Clip Animations…" -> animationPicker()
        "GPU Transitions…" -> gpuTransitionPicker()
        "Background Remove…" -> backgroundRemove()
        "Emoji Stickers…" -> stickerDialog()
        "GIF from Phone…" -> pickFile(PICK_GIF, "image/gif")
        "Search GIFs…" -> gifSearch()
        "Stock Video / Photo…" -> stockSearch()
        "Templates…" -> templatePicker()
        "AutoCut (Silence)" -> autoCut()
        "Beat Sync…" -> beatSync()
        "Reverse Clip" -> reverseClip()
        "Speed Curves…" -> speedCurveDialog()
        "Smooth Slow-mo (AI)…" -> slowMotion()
        "Auto Reframe…" -> autoReframe()
        "Voice Effects…" -> voiceEffects()
        "Duplicate Clip" -> duplicateClip()
    }
}

private fun StudioActivity.pickFile(code: Int, mime: String) {
    stopAll()
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
    intent.addCategory(Intent.CATEGORY_OPENABLE)
    intent.type = mime
    try {
        startActivityForResult(intent, code)
    } catch (e: Exception) {
        toast("No file picker on this phone")
    }
}

// ---------- which clip ----------

/** The selected video or picture clip (not a title). */
private fun StudioActivity.mediaClip(): Clip? {
    val clip = selectedVideoClip() ?: return null
    val asset = project.asset(clip.assetId)
    if (asset == null) {
        toast("Select a video or photo clip, not a title")
        return null
    }
    return clip
}

/** The selected video clip that comes from a real file, with its address. */
private fun StudioActivity.realVideo(): Pair<Clip, Uri>? {
    val clip = mediaClip() ?: return null
    val asset = project.asset(clip.assetId) ?: return null
    val uri = asset.uri
    if (asset.type != VIDEO || uri == null || clip.frozen) {
        toast("This works on an imported video clip")
        return null
    }
    return clip to Uri.parse(uri)
}

private fun StudioActivity.done(clip: Clip, message: String) {
    showClip(clip, Math.min(clip.duration / 2, 0.3f))
    toast(message)
}

private fun StudioActivity.form(title: String, build: (Form) -> Unit, action: String = "Done", onAction: () -> Unit = {}) {
    val form = Form(this)
    build(form)
    sheet(title, action, form, onAction)
}

// ---------- filters and LUT ----------

internal fun StudioActivity.filterPicker() {
    val clip = mediaClip() ?: return
    val categories = StudioLooks.categories()
    val names = categories.map { it.first + "  (" + it.second.size + ")" } + "No filter"
    list("Filters", names.toTypedArray()) { c ->
        if (c == categories.size) {
            project.remember()
            clip.grade = ""
            done(clip, "Filter removed")
            return@list
        }
        val looks = categories[c].second
        list(categories[c].first, looks.toTypedArray()) { i ->
            project.remember()
            clip.grade = looks[i]
            clip.gradeAmount = 1f
            done(clip, looks[i] + " applied")
            filterStrength(clip)
        }
    }
}

private fun StudioActivity.filterStrength(clip: Clip) {
    var everyClip = false
    form("Filter: " + clip.grade.substringAfterLast('/').removePrefix("lut:"), { f ->
        f.slider("Strength", 0f, 1f, clip.gradeAmount, { "${(it * 100).toInt()}%" }) {
            clip.gradeAmount = it
            refreshRecorder()
        }
        f.choices(arrayOf("This clip", "All clips"), 0) { everyClip = it == 1 }
    }) {
        if (everyClip) for (other in project.clips) {
            if (!isVideoTrack(other.track) || other.assetId == -1 || project.locked[other.track]) continue
            other.grade = clip.grade
            other.gradeAmount = clip.gradeAmount
        }
        changed()
    }
}

/** A .cube file picked by the user. */
internal fun StudioActivity.importLut(uri: Uri) {
    val clip = mediaClip() ?: return
    val app = applicationContext
    busy("Import LUT") {
        val file = withContext(Dispatchers.IO) {
            val out = File(studioFolder(app, "lut"), "lut_${System.currentTimeMillis()}.cube")
            app.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            if (parseCube(out.readText()) == null) {
                out.delete()
                null
            } else out
        } ?: throw IllegalStateException("This is not a 3D .cube LUT file.")
        project.remember()
        clip.grade = "lut:" + file.absolutePath
        clip.gradeAmount = 1f
        done(clip, "LUT applied")
    }
}

// ---------- retouch and auto enhance ----------

private fun StudioActivity.retouchDialog() {
    val clip = mediaClip() ?: return
    project.remember()
    form("Retouch (works on skin)", { f ->
        fun percent(v: Float) = "${(v * 100).toInt()}%"
        f.slider("Smooth skin", 0f, 1f, clip.smooth, ::percent) { clip.smooth = it; refreshRecorder() }
        f.slider("Brighten", 0f, 1f, clip.bright, ::percent) { clip.bright = it; refreshRecorder() }
        f.slider("Rosy", 0f, 1f, clip.rosy, ::percent) { clip.rosy = it; refreshRecorder() }
    }) { changed() }
    showClip(clip, clip.duration / 2)
}

internal fun StudioActivity.autoEnhance() {
    val (clip, uri) = realVideo() ?: return
    val app = applicationContext
    busy("Auto Enhance") { status ->
        status("Looking at the picture…")
        val from = (clip.offset * 1000).toLong()
        val to = from + (clip.duration * clip.speed * 1000).toLong()
        val result = withContext(Dispatchers.IO) {
            val sample = com.clipverse.app.feature.proeditor.Clip(id = 1L, uri = uri, sourceDurationMs = to,
                startMs = from, endMs = to, width = 16, height = 9)
            AutoEnhance.analyze(app, listOf(sample))
        } ?: throw IllegalStateException("The video could not be read.")
        project.remember()
        clip.brightness = result[0]
        clip.contrast = 1f + result[1]
        clip.saturation = 1f + result[2]
        clip.red = 1f + result[3]
        clip.blue = 1f - result[3]
        done(clip, "Colour corrected")
    }
}

// ---------- GPU effects, animations, transitions ----------

/** Pictures of the effects (from the app's assets) in rows; a tap picks one. */
internal fun StudioActivity.thumbGrid(title: String, folder: String, ids: List<String>, nameOf: (String) -> String, onPick: (String) -> Unit) {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(8), dp(4), dp(8), dp(4))
    val scroll = ScrollView(this)
    scroll.addView(box)
    val dialog = AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Cancel", null).create()
    val per = 5
    var row = LinearLayout(this)
    for ((i, id) in ids.withIndex()) {
        if (i % per == 0) {
            row = LinearLayout(this)
            box.addView(row)
        }
        val cell = LinearLayout(this)
        cell.orientation = LinearLayout.VERTICAL
        cell.gravity = Gravity.CENTER
        cell.setPadding(dp(2), dp(2), dp(2), dp(2))
        cell.setBackgroundResource(R.drawable.studio_btn)
        val picture = ImageView(this)
        picture.scaleType = ImageView.ScaleType.CENTER_CROP
        runCatching { assets.open("$folder/$id.webp").use { picture.setImageBitmap(BitmapFactory.decodeStream(it)) } }
        cell.addView(picture, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)))
        val text = TextView(this)
        text.text = nameOf(id)
        text.textSize = 8.5f
        text.gravity = Gravity.CENTER
        text.setSingleLine()
        text.setTextColor(0xFFE4E4E6.toInt())
        cell.addView(text)
        cell.setOnClickListener {
            dialog.dismiss()
            onPick(id)
        }
        val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        params.setMargins(dp(2), dp(2), dp(2), dp(2))
        row.addView(cell, params)
    }
    // keep the cells of the last row as wide as the others
    for (i in row.childCount until per) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    dialog.show()
}

private fun StudioActivity.categoryPicker(title: String, categories: List<Pair<String, List<String>>>, folder: String,
                                          nameOf: (String) -> String, none: String, onPick: (String) -> Unit) {
    val names = categories.map { it.first + "  (" + it.second.size + ")" } + none
    list(title, names.toTypedArray()) { c ->
        if (c == categories.size) onPick("")
        else thumbGrid(categories[c].first, folder, categories[c].second, nameOf, onPick)
    }
}

internal fun StudioActivity.clipFxPicker() {
    val clip = mediaClip() ?: return
    categoryPicker("Clip Effects", FxLibrary.categories, "fx/thumbs", FxLibrary::nameOf, "No effect") { id ->
        project.remember()
        clip.fxLib = id
        clip.fxLibAmount = 1f
        done(clip, if (id.isEmpty()) "Effect removed" else FxLibrary.nameOf(id) + " applied")
        if (id.isNotEmpty()) form("Effect: " + FxLibrary.nameOf(id), { f ->
            f.slider("Strength", 0f, 1f, 1f, { "${(it * 100).toInt()}%" }) {
                clip.fxLibAmount = it
                refreshRecorder()
            }
        }) { changed() }
    }
}

private fun StudioActivity.animationPicker() {
    val clip = selectedVideoClip() ?: return
    var closing = false
    val which = arrayOf("In (start of clip)", "Out (end of clip)")
    list("Clip Animations", which) { w ->
        closing = w == 1
        val apply = { id: String ->
            project.remember()
            if (closing) clip.animOut = id else clip.animIn = id
            showClip(clip, if (closing) Math.max(0f, clip.duration - 0.3f) else 0.2f)
            timeline.playhead = clip.start + if (closing) Math.max(0f, clip.duration - 0.25f) else 0.2f
            changed()
            toast(if (id.isEmpty()) "Animation removed" else "Animation added. Press Play to see it.")
        }
        if (clip.assetId == -1) {
            list(which[w], CLIP_ANIMS) { i -> apply(if (i == 0) "" else CLIP_ANIMS[i]) }
        } else categoryPicker(which[w], ClipAnims.categories, "anim/thumbs", ClipAnims::nameOf, "No animation", apply)
    }
}

private fun StudioActivity.gpuTransitionPicker() {
    val clip = selectedVideoClip() ?: return
    if (clip.track != V1 || project.scene().previous(clip) == null) {
        toast("Select the second of two touching clips on V1")
        return
    }
    val all = GlTransitions.ids
    // groups of the alphabet, so that a few hundred transitions stay easy to find
    val groups = all.sorted().chunked(30).map { (ClipAnims.nameOf(it.first()) + " – " + ClipAnims.nameOf(it.last())) to it }
    categoryPicker("GPU Transitions (" + all.size + ")", groups, "trans/thumbs", ClipAnims::nameOf, "No transition") { id ->
        applyTransition(clip, if (id.isEmpty()) "No Transition" else "gl:$id")
    }
}

// ---------- background remove, reverse, slow motion: a new file replaces the clip's source ----------

/** Puts the file [file] (holding exactly the clip's part) in place of the clip's source. */
internal suspend fun StudioActivity.useNewSource(clip: Clip, file: File, name: String, speed: Float, message: String,
                                                  newDuration: Float? = null) {
    val length = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(file.absolutePath)
            (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L) / 1000f
        } finally {
            reader.release()
        }
    }
    if (length <= 0f) throw IllegalStateException("The result could not be read.")
    val asset = project.addAsset(name.take(40), VIDEO, length, 6)
    asset.uri = Uri.fromFile(file).toString()
    val app = applicationContext
    val (thumb, sound) = withContext(Dispatchers.IO) {
        val extractor = android.media.MediaExtractor()
        val sound = try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any {
                (extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME) ?: "").startsWith("audio/")
            }
        } finally {
            extractor.release()
        }
        asset.hasAudio = sound
        if (sound) AudioCache.prepare(app, asset)
        makeThumb(VIDEO, asset.uri ?: "") to sound
    }
    asset.hasAudio = sound
    thumb?.let { thumbs[asset.id] = it }
    val now = project.clip(clip.id) ?: throw IllegalStateException("The clip was removed.")
    project.remember()
    if (newDuration != null) {
        // a longer clip pushes the clips after it along
        val extra = Math.max(0f, newDuration - now.duration)
        for (c in project.clips) if (c.track == now.track && c.id != now.id && c.start >= now.end - 0.001f) c.start += extra
        now.duration = newDuration
    }
    now.assetId = asset.id
    now.offset = 0f
    now.speed = speed
    // never longer than what the new file holds
    now.duration = Math.min(now.duration, length / speed)
    showBin(VIDEO)
    done(now, message)
}

private fun StudioActivity.backgroundRemove() {
    val (clip, uri) = realVideo() ?: return
    val length = clip.duration * clip.speed
    if (length > BackgroundRemover.MAX_SEC + 0.4f) {
        message("Background Remove", "This works on clips up to ${BackgroundRemover.MAX_SEC} seconds. Split or trim the clip first.")
        return
    }
    list("Background Remove (finds people)", BackgroundRemover.modeNames.toTypedArray()) { mode ->
        runBackgroundRemove(clip, uri, mode)
    }
}

internal fun StudioActivity.runBackgroundRemove(clip: Clip, uri: Uri, mode: Int) {
    val app = applicationContext
    val length = clip.duration * clip.speed
    busy("Background Remove") { status ->
        status("Preparing…")
        val out = File(studioFolder(app, "made"), "bg_${System.currentTimeMillis()}.mp4")
        val from = (clip.offset * 1000).toLong()
        val ok = BackgroundRemover.make(app, uri, from, from + (length * 1000).toLong(), mode, out) { percent ->
            status("$percent%")
        }
        if (!ok) {
            out.delete()
            throw IllegalStateException("The background could not be removed on this clip.")
        }
        useNewSource(clip, out, "BG " + BackgroundRemover.modeNames[mode], clip.speed, "Background changed")
    }
}

internal fun StudioActivity.reverseClip() {
    val (clip, uri) = realVideo() ?: return
    val length = clip.duration * clip.speed
    if (length > 30.4f) {
        message("Reverse", "Reverse works on clips up to 30 seconds. Split or trim first.")
        return
    }
    val app = applicationContext
    busy("Reverse") { status ->
        status("Writing the clip backwards…")
        val out = File(studioFolder(app, "made"), "reverse_${System.currentTimeMillis()}.mp4")
        val from = (clip.offset * 1000).toLong()
        ReverseVideo.make(app, uri, from, from + (length * 1000).toLong(), out)
        useNewSource(clip, out, "Reversed", clip.speed, "Clip reversed")
    }
}

private fun StudioActivity.slowMotion() {
    val (clip, uri) = realVideo() ?: return
    val length = clip.duration * clip.speed
    if (length > 10.4f) {
        message("Smooth Slow-mo", "This works on clips up to 10 seconds. Split or trim first.")
        return
    }
    list("Smooth Slow-mo (ClipVerse AI server, needs login)", arrayOf("2x slower", "4x slower")) { pick ->
        val factor = if (pick == 0) 2 else 4
        val app = applicationContext
        busy("Smooth Slow-mo") { status ->
            status("Preparing…")
            val folder = studioFolder(app, "ai")
            var at = clip.offset.toDouble()
            var temporary = true
            val part = withContext(Dispatchers.IO) {
                val cut = File(folder, "part_${System.currentTimeMillis()}.mp4")
                val inside = SegmentCut.cut(app, uri, (clip.offset * 1000).toLong(), ((clip.offset + length) * 1000).toLong(), cut)
                if (inside != null) {
                    at = inside / 1000.0
                    cut
                } else {
                    temporary = uri.scheme != "file"
                    AiServer.toFile(app, uri, folder)
                }
            }
            val out = File(folder, "slowmo_${System.currentTimeMillis()}.mp4")
            try {
                AiServer.process(part, "slowmo", at, length.toDouble(), factor, out, status)
            } finally {
                if (temporary) part.delete()
            }
            // the new file is slower itself: it plays at normal speed and needs more room on the track
            val old = project.clip(clip.id) ?: return@busy
            useNewSource(old, out, "Slow-mo ${factor}x", 1f, "Smooth slow motion ready", length * factor)
        }
    }
}

// ---------- AutoCut, Beat Sync, speed curves, reframe, duplicate ----------

internal fun StudioActivity.autoCut() {
    val app = applicationContext
    val targets = project.clips.filter { c ->
        val asset = project.asset(c.assetId)
        c.track == V1 && !project.locked[c.track] && asset != null && asset.type == VIDEO && asset.uri != null &&
                asset.hasAudio && !c.muted && !c.frozen
    }.sortedByDescending { it.start }       // from the end, so earlier clips do not move under our feet
    if (targets.isEmpty()) {
        message("AutoCut", "Put a video with sound on V1 first. AutoCut removes its silent parts.")
        return
    }
    busy("AutoCut") { status ->
        status("Listening for silent parts…")
        val plans = withContext(Dispatchers.IO) {
            targets.map { c ->
                ensureActive()
                val uri = Uri.parse(project.asset(c.assetId)?.uri)
                val from = (c.offset * 1000).toLong()
                c to AutoCut.keepParts(app, uri, from, from + (c.duration * c.speed * 1000).toLong())
            }
        }
        val before = project.state()
        var removed = 0f
        for ((clip, keep) in plans) {
            if (keep == null) continue
            removed += project.keepOnly(clip, keep.map { Part(it.first / 1000f, it.second / 1000f) })
        }
        if (removed <= 0f) {
            message("AutoCut", "No long silent part was found.")
            return@busy
        }
        project.remember(before)
        timeline.playhead = 0f
        changed()
        toast("Removed %.1f seconds of silence".format(removed))
    }
}

private fun StudioActivity.beatSync() {
    val selected = project.clip(timeline.selectedId)
    val music = if (selected != null && !isVideoTrack(selected.track)) selected
        else project.clips.filter { !isVideoTrack(it.track) }.maxByOrNull { it.duration }
    val uri = music?.let { project.asset(it.assetId)?.uri }
    if (music == null || uri == null || uri.startsWith("pcm:")) {
        message("Beat Sync", "Put a music file on an audio track first, then the video is cut on its beats.")
        return
    }
    list("Cut the video on…", arrayOf("Every beat", "Every 2nd beat", "Every 4th beat")) { pick ->
        runBeatSync(music, uri, intArrayOf(1, 2, 4)[pick])
    }
}

internal fun StudioActivity.runBeatSync(music: Clip, uri: String, every: Int) {
    val app = applicationContext
    busy("Beat Sync") { status ->
        status("Finding the beat…")
        val beats = withContext(Dispatchers.IO) { BeatDetector.detect(app, Uri.parse(uri), (music.offset * 1000).toLong()) }
        if (beats.size < 3) throw IllegalStateException("No clear beat was found in this music.")
        val times = ArrayList<Float>()
        for (t in beatTimes(music, beats.map { it / 1000f }, every)) {
            // shorter pieces than this only flicker
            if (times.isEmpty() || t - times.last() >= 0.6f) times.add(t)
        }
        val before = project.state()
        val made = project.cutAt(times)
        if (made == 0) throw IllegalStateException("No beat falls inside a video clip.")
        project.remember(before)
        changed()
        toast("Cut on $made beats")
    }
}

private fun StudioActivity.speedCurveDialog() {
    val clip = mediaClip() ?: return
    list("Speed Curves", speedCurves.map { it.name }.toTypedArray()) { i ->
        val before = project.state()
        if (project.speedCurve(clip, speedCurves[i].parts)) {
            project.remember(before)
            done(clip, speedCurves[i].name + " speed curve")
        } else toast("The clip is too short for this curve")
    }
}

private fun StudioActivity.autoReframe() {
    val names = arrayOf("9:16 (Shorts, Reels)", "1:1 (Square)", "4:5 (Feed)", "16:9 (Wide)")
    val shapes = floatArrayOf(9f / 16f, 1f, 4f / 5f, 16f / 9f)
    list("Auto Reframe (fills the frame from the centre)", names) { pick ->
        val app = applicationContext
        val media = project.clips.filter { isVideoTrack(it.track) && !project.locked[it.track] && it.assetId != -1 }
        busy("Auto Reframe") { status ->
            status("Reading the clips…")
            val sizes = withContext(Dispatchers.IO) {
                media.associate { c -> c.id to project.asset(c.assetId)?.let { pictureSize(app, it) } }
            }
            val before = project.state()
            project.aspect = shapes[pick]
            for (c in media) {
                val size = sizes[c.id] ?: continue
                // small pictures placed as picture-in-picture keep their place
                if (c.track != V1 && c.scale < 0.95f) continue
                c.scale = fillScale(size[0], size[1], shapes[pick])
                c.x = 0f
                c.y = 0f
            }
            project.remember(before)
            refreshPlayer()
            changed()
            toast("Frame changed to " + names[pick])
        }
    }
}

/** Width and height as the picture is shown (rotation applied). */
private fun pictureSize(context: android.content.Context, asset: Asset): IntArray? {
    val uri = asset.uri ?: return null
    return try {
        if (asset.type == PHOTO) loadPhoto(context, uri, 640)?.let { intArrayOf(it.width, it.height) }
        else {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(context, Uri.parse(uri))
                fun number(key: Int) = reader.extractMetadata(key)?.toIntOrNull() ?: 0
                val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val turned = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
                if (w <= 0 || h <= 0) null else if (turned) intArrayOf(h, w) else intArrayOf(w, h)
            } finally {
                reader.release()
            }
        }
    } catch (e: Exception) {
        null
    }
}

private fun StudioActivity.duplicateClip() {
    val clip = selectedClip() ?: return
    project.remember()
    val copy = clip.copy(id = project.newClipId(), start = project.freeStart(clip.track, clip.end, clip.duration),
        transition = "None", crossfade = 0f, link = 0, group = 0)
    project.clips.add(copy)
    timeline.selectedId = copy.id
    done(copy, "Clip duplicated")
}

// ---------- voice effects ----------

private fun StudioActivity.voiceEffects() {
    val clip = selectedClip() ?: return
    val asset = project.asset(clip.assetId)
    if (asset == null || !asset.hasAudio) {
        toast("Select a clip with sound")
        return
    }
    project.remember()
    var now = voiceFxPitch.indexOfFirst { Math.abs(it - clip.pitch) < 0.01f }.coerceAtLeast(0)
    form("Voice Effects", { f ->
        f.label("Voice")
        f.grid(voiceFxNames.toTypedArray(), now, 5) {
            now = it
            clip.pitch = voiceFxPitch[it]
        }
        f.label("Noise reduction (hiss, fan, rumble)")
        f.choices(arrayOf("Off", "On"), if (clip.denoise) 1 else 0) { clip.denoise = it == 1 }
    }) {
        changed()
        toast("Press Play to hear it")
    }
}

// ---------- stickers, GIF, stock, templates ----------

/** A title-like layer at the playhead on the top free track. */
private fun StudioActivity.placeLayer(text: String, seconds: Float, size: Float, y: Float, at: Float): Clip? {
    val free = (0 until VIDEO_TRACKS).filter { !project.locked[it] }
    if (free.isEmpty()) {
        toast("All video tracks are locked")
        return null
    }
    val track = free.firstOrNull { project.freeStart(it, at, seconds) == at } ?: free[0]
    val clip = Clip(project.newClipId(), -1, track, project.freeStart(track, at, seconds), seconds,
        title = text, titleStyle = "Center Title")
    clip.size = size
    clip.posY = y
    project.clips.add(clip)
    return clip
}

internal fun StudioActivity.stickerDialog() {
    stopAll()
    var motion = ""
    var dialog: AlertDialog? = null
    val f = Form(this)
    f.label("Movement")
    val motions = arrayOf("None") + STICKER_MOTIONS
    f.choices(motions, 0) { motion = if (it == 0) "" else motions[it] }
    f.label("Tap a sticker. Drag it on the Recorder to move it.")
    var row = LinearLayout(this)
    for ((i, emoji) in stickerEmojis.withIndex()) {
        if (i % 7 == 0) {
            row = LinearLayout(this)
            f.box.addView(row)
        }
        val b = TextView(this)
        b.text = emoji
        b.textSize = 24f
        b.gravity = Gravity.CENTER
        b.setOnClickListener {
            val before = project.state()
            val at = timeline.playhead
            val clip = placeLayer(emoji, 3f, 0.2f, 0.5f, at) ?: return@setOnClickListener
            clip.motion = motion.ifEmpty { clip.motion }
            project.remember(before)
            timeline.selectedId = clip.id
            dialog?.dismiss()
            done(clip, "Sticker added")
        }
        row.addView(b, LinearLayout.LayoutParams(0, dp(40), 1f))
    }
    val scroll = ScrollView(this)
    scroll.addView(f.box)
    dialog = AlertDialog.Builder(this).setTitle("Emoji Stickers").setView(scroll).setNegativeButton("Close", null).show()
}

/** A GIF from a file or the search, placed as a small animated layer. */
internal fun StudioActivity.addGif(uri: Uri, name: String) {
    val app = applicationContext
    busy("GIF") {
        val file = withContext(Dispatchers.IO) {
            val out = File(studioFolder(app, "gif"), "gif_${System.currentTimeMillis()}.gif")
            app.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            if (GifFrames.open(out) == null) {
                out.delete()
                null
            } else out
        } ?: throw IllegalStateException("This GIF could not be loaded.")
        val asset = project.addAsset(name.take(30), PHOTO, 4f, 6)
        asset.uri = Uri.fromFile(file).toString()
        val thumb = withContext(Dispatchers.IO) { makeThumb(PHOTO, asset.uri ?: "") }
        thumb?.let { thumbs[asset.id] = it }
        val before = project.state()
        val at = timeline.playhead
        val free = (0 until V1).filter { !project.locked[it] }
        if (free.isEmpty()) throw IllegalStateException("Unlock a track above V1 first.")
        val track = free.lastOrNull { project.freeStart(it, at, 3f) == at } ?: free.last()
        val clip = project.add(asset, track, at, 0f, 3f)
        clip.scale = 0.45f
        project.remember(before)
        timeline.selectedId = clip.id
        showBin(PHOTO)
        done(clip, "GIF added. Drag it on the Recorder to move it.")
    }
}

private fun StudioActivity.askQuery(title: String, onSearch: (String) -> Unit) {
    stopAll()
    val input = EditText(this)
    input.hint = "Search…"
    input.inputType = InputType.TYPE_CLASS_TEXT
    input.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
    AlertDialog.Builder(this).setTitle(title).setView(input)
        .setPositiveButton("Search") { _, _ -> if (input.text.isNotBlank()) onSearch(input.text.toString()) }
        .setNegativeButton("Cancel", null).show()
}

/** Search results as small pictures: (picture address, what to do when tapped). */
private suspend fun StudioActivity.results(title: String, items: List<Pair<String, () -> Unit>>) {
    if (items.isEmpty()) {
        message(title, "Nothing was found.")
        return
    }
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    val scroll = ScrollView(this)
    scroll.addView(box)
    val dialog = AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Close", null).create()
    val views = ArrayList<Pair<ImageView, String>>()
    var row = LinearLayout(this)
    for ((i, item) in items.take(30).withIndex()) {
        if (i % 4 == 0) {
            row = LinearLayout(this)
            box.addView(row)
        }
        val picture = ImageView(this)
        picture.scaleType = ImageView.ScaleType.CENTER_CROP
        picture.setBackgroundColor(0xFF2B2C30.toInt())
        picture.setOnClickListener {
            dialog.dismiss()
            item.second()
        }
        val params = LinearLayout.LayoutParams(0, dp(74), 1f)
        params.setMargins(dp(2), dp(2), dp(2), dp(2))
        row.addView(picture, params)
        views.add(picture to item.first)
    }
    for (i in row.childCount until 4) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    dialog.show()
    val app = applicationContext
    jobs.launch {
        for ((i, view) in views.withIndex()) {
            val picture = withContext(Dispatchers.IO) {
                val file = File(app.cacheDir, "thumb_${System.currentTimeMillis()}_$i")
                val small = if (GifApi.download(view.second, file)) BitmapFactory.decodeFile(file.absolutePath) else null
                file.delete()
                small
            }
            if (!dialog.isShowing) break
            picture?.let { view.first.setImageBitmap(it) }
        }
    }
}

private fun StudioActivity.gifSearch() {
    askQuery("Search GIFs") { query ->
        busy("Search GIFs") { status ->
            status("Searching…")
            val found = GifApi.search(query)
            val app = applicationContext
            results("GIFs: $query", found.map { item ->
                item.thumb to {
                    busy("GIF") {
                        val file = File(app.cacheDir, "gif_dl.gif")
                        if (!GifApi.download(item.gif, file)) throw IllegalStateException("The GIF could not be downloaded.")
                        addGif(Uri.fromFile(file), query)
                    }
                }
            })
        }
    }
}

private fun StudioActivity.stockSearch() {
    list("Stock (Pixabay)", arrayOf("Videos", "Photos")) { kind ->
        val video = kind == 0
        askQuery(if (video) "Search stock videos" else "Search stock photos") { query ->
            busy("Stock") { status ->
                status("Searching…")
                val found = try {
                    StockApi.search(video, query)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw IllegalStateException(if (e.message?.contains("404") == true)
                        "Stock is not switched on at the ClipVerse server yet (api/stock is missing there)." else e.message ?: "Stock search failed.")
                }
                val app = applicationContext
                results("Pixabay: $query", found.map { item ->
                    item.thumb to {
                        busy("Download") { progress ->
                            progress("Downloading…")
                            val file = File(studioFolder(app, "stock"), "stock_${System.currentTimeMillis()}." + if (video) "mp4" else "jpg")
                            if (!GifApi.download(item.url, file)) {
                                file.delete()
                                throw IllegalStateException("The download failed. Check the internet.")
                            }
                            importFile(Uri.fromFile(file), "Stock $query", if (video) VIDEO else PHOTO)
                        }
                    }
                })
            }
        }
    }
}

private fun StudioActivity.templatePicker() {
    if (project.clips.none { isVideoTrack(it.track) && it.assetId != -1 }) {
        toast("Add a video first")
        return
    }
    list("Templates (filter + title + sticker)", editorTemplates.map { it.emoji + "  " + it.name }.toTypedArray()) { i ->
        applyTemplate(i)
    }
}

internal fun StudioActivity.applyTemplate(index: Int) {
    val t = editorTemplates[index]
    stopAll()
    val before = project.state()
    val filter = filterDefs.getOrNull(t.filterIndex)?.takeIf { it.look != null }
    for (c in project.clips) {
        if (!isVideoTrack(c.track) || c.assetId == -1 || project.locked[c.track]) continue
        c.grade = filter?.name ?: ""
        c.gradeAmount = t.intensity
    }
    if (t.crop == "9:16") project.aspect = 9f / 16f
    val at = timeline.playhead
    val title = placeLayer(t.title, 3f, 0.09f, 0.2f, at)
    title?.look = textLooks().getOrNull(t.titleStyle)?.name ?: ""
    placeLayer(t.sticker, 3f, 0.16f, 0.75f, at)?.motion = "Pulse"
    project.remember(before)
    refreshPlayer()
    title?.let { done(it, t.name + " template applied") } ?: changed()
}
