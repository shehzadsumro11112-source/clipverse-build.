package com.clipverse.app.studio

import com.clipverse.app.R
import android.app.AlertDialog
import android.content.ClipData
import android.content.DialogInterface
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/* Effects panel and editing dialogs. */

private val percent = { v: Float -> Math.round(v * 100).toString() + "%" }
private val seconds = { v: Float -> String.format(java.util.Locale.US, "%.1fs", v) }
private val decibels = { v: Float -> String.format(java.util.Locale.US, "%+.0f dB", v) }

private fun snap(value: Float, to: Float) = if (Math.abs(value - to) < 0.015f) to else value

private val GROUPS = arrayOf(
    "Colour" to arrayOf("Colour Correction…", "3-Way Colour…", "Tone Curve…"),
    "Mask & Motion" to arrayOf("Mask…", "Motion Tracker…", "Stabilizer…", "Keyframes…", "3D Layouter…", "Multicam…"),
    "Video Filters" to (arrayOf("Colour Correction…") + VIDEO_FX +
            arrayOf("Black & White", "Vintage", "Warm", "Cold", "Sepia", "Vivid", "Bright", "No Filter")),
    "Keyers" to arrayOf("Chroma Key…", "Luminance Key…", "Track Matte", "Remove Key"),
    "Layouter & Blend" to (arrayOf("Layouter…", "PiP Top Left", "PiP Top Right", "PiP Bottom Left",
        "PiP Bottom Right", "Left Half", "Right Half", "Full Screen") + BLENDS),
    "Transitions" to (TRANSITIONS + arrayOf("GPU Transitions…", "No Transition")),
    "Movie" to arrayOf("Import Hollywood VFX…", "My VFX Library", "Movie Filters…", "Cinema Bars", "Film Grain", "Film Burn", "Old Film", "Vignette",
        "Light Leak", "Lens Flare", "VHS", "Super 8", "Double Exposure", "Clear Movie Effects"),
    "Looks & Beauty" to arrayOf("Filters…", "Import LUT (.cube)…", "Retouch…", "Auto Enhance", "Clip Effects…",
        "Clip Animations…", "Background Remove…"),
    "Stickers & Media" to arrayOf("Emoji Stickers…", "GIF from Phone…", "Search GIFs…", "Stock Video / Photo…", "Templates…"),
    "Smart Tools" to arrayOf("AutoCut (Silence)", "Beat Sync…", "Reverse Clip", "Speed Curves…", "Smooth Slow-mo (AI)…",
        "Auto Reframe…", "Voice Effects…", "Duplicate Clip"),
    "Titles" to arrayOf("Center Title", "Lower Third", "Gold Title", "✎ Edit Title", "Text Styles…", "Auto Captions…"),
    "Audio Filters" to arrayOf("Volume / Fade…", "EQ / Comp / Gate…", "Normalize", "Mute / Unmute",
        "Audio Mixer…", "Volume Keyframes…", "Crossfade…"),
    "Speed & Time" to arrayOf("0.5x Slow", "1x Normal", "2x Fast", "Custom Speed…", "Freeze Frame",
        "Slip / Slide / Roll…", "Close Gaps")
)

/** Tree of effect groups; a search shows every matching effect. */
internal fun StudioActivity.showEffects() {
    val list = view<LinearLayout>(R.id.effectList)
    list.removeAllViews()
    val search = view<EditText>(R.id.effectSearch).text.toString().trim()

    fun row(text: String, header: Boolean): TextView {
        val item = TextView(this)
        item.text = text
        item.setTextColor(if (header) 0xFFE5B94E.toInt() else 0xFFE4E4E6.toInt())
        item.textSize = 9.5f
        item.setSingleLine()
        item.gravity = Gravity.CENTER_VERTICAL
        item.setPadding(dp(if (header) 4 else 14), 0, dp(2), 0)
        item.setBackgroundResource(if (header) R.drawable.studio_menu_bg else R.drawable.studio_btn)
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(21))
        params.setMargins(dp(2), dp(1), dp(2), 0)
        list.addView(item, params)
        return item
    }

    for ((group, names) in GROUPS) {
        val matches = names.filter { search.isEmpty() || it.contains(search, true) || group.contains(search, true) }
        if (matches.isEmpty()) continue
        val open = search.isNotEmpty() || openGroups.contains(group)
        row((if (open) "▾ " else "▸ ") + group, true).setOnClickListener {
            if (!openGroups.remove(group)) openGroups.add(group)
            showEffects()
        }
        if (!open) continue
        for (name in matches) {
            val item = row(name, false)
            item.setOnClickListener { effectTapped(group, name) }
            if (group == "Transitions" && name in TRANSITIONS) {
                item.setOnLongClickListener { v ->
                    v.startDrag(ClipData.newPlainText("transition", name), View.DragShadowBuilder(v), name, 0)
                    true
                }
            }
        }
    }
}

private fun StudioActivity.effectTapped(group: String, name: String) {
    if (name in EXTRA_MENU) {
        extraTool(name)
        return
    }
    if (group == "Movie") {
        movieTapped(name)
        return
    }
    when (group) {
        "Colour" -> when (name) {
            "3-Way Colour…" -> threeWayDialog()
            "Tone Curve…" -> curveDialog()
            else -> adjustDialog()
        }
        "Mask & Motion" -> when (name) {
            "Mask…" -> maskDialog()
            "Motion Tracker…" -> startTracking()
            "Stabilizer…" -> stabilizeClip()
            "Keyframes…" -> keyframeDialog()
            "3D Layouter…" -> tiltDialog()
            else -> multicam()
        }
        "Video Filters" -> {
            if (name == "Colour Correction…") {
                adjustDialog()
                return
            }
            val clip = selectedVideoClip() ?: return
            if (name in VIDEO_FX) fxDialog(clip, name)
            else edit(clip, "$name applied") {
                if (name == "No Filter") {
                    clip.filter = "None"
                    clip.fx = "None"
                } else clip.filter = name
            }
        }
        "Keyers" -> when (name) {
            "Chroma Key…" -> chromaDialog()
            "Luminance Key…" -> lumaDialog()
            "Track Matte" -> trackMatte()
            else -> {
                val clip = selectedVideoClip() ?: return
                edit(clip, "Key removed") { clip.key = "None" }
            }
        }
        "Layouter & Blend" -> {
            if (name == "Layouter…") {
                layouterDialog()
                return
            }
            val clip = selectedVideoClip() ?: return
            if (name in BLENDS) edit(clip, "Blend: $name") { clip.blend = name }
            else edit(clip, name) { preset(clip, name) }
        }
        "Transitions" -> {
            val clip = selectedVideoClip() ?: return
            applyTransition(clip, if (name == "No Transition") "None" else name)
        }
        "Titles" -> when (name) {
            "✎ Edit Title" -> editSelectedTitle()
            "Text Styles…" -> textStylePicker()
            "Auto Captions…" -> autoCaptions()
            else -> addTitle(name)
        }
        "Audio Filters" -> when (name) {
            "Volume / Fade…" -> clipAudioDialog()
            "EQ / Comp / Gate…" -> audioFilterDialog()
            "Normalize" -> normalize()
            "Audio Mixer…" -> mixerDialog()
            "Volume Keyframes…" -> volumeKeyDialog()
            "Crossfade…" -> crossfadeDialog()
            else -> {
                val clip = selectedClip() ?: return
                stopAll()
                project.remember()
                clip.muted = !clip.muted
                changed()
                toast(if (clip.muted) "Clip muted" else "Clip unmuted")
            }
        }
        else -> when (name) {
            "Custom Speed…" -> speedDialog()
            "Freeze Frame" -> freezeFrame()
            "Slip / Slide / Roll…" -> trimDialog()
            "Close Gaps" -> closeGaps()
            else -> setSpeed(if (name.startsWith("0.5")) 0.5f else if (name.startsWith("2")) 2f else 1f)
        }
    }
}

private fun preset(clip: Clip, name: String) {
    clip.keys = emptyList()
    clip.tiltX = 0f
    clip.tiltY = 0f
    clip.scale = 1f
    clip.x = 0f
    clip.y = 0f
    clip.rotation = 0f
    clip.cropL = 0f
    clip.cropR = 0f
    clip.cropT = 0f
    clip.cropB = 0f
    when (name) {
        "Left Half", "Right Half" -> {
            clip.cropL = 0.25f
            clip.cropR = 0.25f
            clip.x = if (name == "Left Half") -0.25f else 0.25f
        }
        "Full Screen" -> {
            clip.border = 0f
            clip.shadow = false
            clip.opacity = 1f
        }
        else -> {
            clip.scale = 0.35f
            clip.x = if (name.endsWith("Left")) -0.3f else 0.3f
            clip.y = if (name.contains("Top")) -0.3f else 0.3f
            clip.border = 0.2f
            clip.shadow = true
        }
    }
}

/** Moves the playhead into the clip if needed, so the change can be seen. */
internal fun StudioActivity.showClip(clip: Clip, inside: Float) {
    stopAll()
    if (timeline.playhead < clip.start || timeline.playhead >= clip.end) {
        timeline.playhead = clip.start + inside
    }
    timeline.keepPlayheadVisible()
    changed()
}

private fun StudioActivity.edit(clip: Clip, done: String, change: () -> Unit) {
    project.remember()
    change()
    showClip(clip, clip.duration / 2)
    toast(done)
}

internal fun StudioActivity.applyTransition(clip: Clip, name: String) {
    stopAll()
    project.remember()
    clip.transition = name
    timeline.playhead = clip.start + clip.transitionLength() * 0.5f
    timeline.keepPlayheadVisible()
    changed()
    toast(if (name == "None") "Transition removed" else "$name applied")
}

internal fun StudioActivity.setSpeed(speed: Float) {
    val clip = selectedClip() ?: return
    if (clip.frozen) {
        toast("A freeze frame has no speed")
        return
    }
    if (clip.speed == speed) return
    stopAll()
    project.remember()
    project.setSpeed(clip, speed)
    changed()
}

/** Changes show immediately; Done records one undo step, Cancel puts everything back. */
internal fun StudioActivity.liveDialog(form: Form, title: String, before: State) {
    form.show(title) { keep ->
        if (!keep) project.restore(before)
        else if (!before.sameAs(project.state())) project.remember(before)
        changed()
    }
}

internal fun StudioActivity.speedDialog() {
    val clip = selectedClip() ?: return
    if (clip.frozen) return
    showClip(clip, 0f)
    val before = project.state()
    val form = Form(this)
    form.slider("Speed", 0.25f, 4f, clip.speed, { v -> String.format(java.util.Locale.US, "%.2fx", v) }) {
        project.setSpeed(clip, snap(snap(it, 1f), 2f))
        refreshRecorder()
    }
    liveDialog(form, "Speed", before)
}

internal fun StudioActivity.fxDialog(clip: Clip, name: String) {
    showClip(clip, clip.duration / 2)
    val before = project.state()
    clip.fx = name
    refreshRecorder()
    val form = Form(this)
    if (name !in arrayOf("Mirror", "Flip", "Negative")) {
        form.slider("Strength", 0.05f, 1f, clip.fxAmount, percent) {
            clip.fxAmount = it
            refreshRecorder()
        }
    }
    form.button("Remove this filter") {
        clip.fx = "None"
        form.close()
    }
    liveDialog(form, name, before)
}

internal fun StudioActivity.adjustDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, clip.duration / 2)
    val before = project.state()
    val form = Form(this)
    fun slider(name: String, min: Float, max: Float, value: Float, set: (Float) -> Unit): (Float) -> Unit =
        form.slider(name, min, max, value, percent) {
            set(it)
            refreshRecorder()
        }
    val photo = project.asset(clip.assetId)?.let { it.type != AUDIO && !it.isAdjustment() } == true
    var setters: List<(Float) -> Unit> = emptyList()
    if (photo) form.button("\u2728 Auto colour (white balance + levels)") {
        autoColourFor(clip) { a ->
            clip.red = a.red
            clip.green = a.green
            clip.blue = a.blue
            clip.contrast = a.contrast
            clip.brightness = a.brightness
            val values = floatArrayOf(a.brightness, a.contrast, clip.saturation, a.red, a.green, a.blue)
            for (i in setters.indices) setters[i](values[i])
            refreshRecorder()
        }
    }
    val bright = slider("Brightness", -0.5f, 0.5f, clip.brightness) { clip.brightness = snap(it, 0f) }
    val contrast = slider("Contrast", 0.5f, 1.5f, clip.contrast) { clip.contrast = snap(it, 1f) }
    val saturation = slider("Saturation", 0f, 2f, clip.saturation) { clip.saturation = snap(it, 1f) }
    form.slider("Hue", -180f, 180f, clip.hue, { v -> Math.round(v).toString() + "°" }) {
        clip.hue = if (Math.abs(it) < 3f) 0f else it
        refreshRecorder()
    }
    val red = slider("Red", 0f, 2f, clip.red) { clip.red = snap(it, 1f) }
    val green = slider("Green", 0f, 2f, clip.green) { clip.green = snap(it, 1f) }
    val blue = slider("Blue", 0f, 2f, clip.blue) { clip.blue = snap(it, 1f) }
    setters = listOf(bright, contrast, saturation, red, green, blue)
    form.label("Safe colour (TV broadcast): lowers only colours too strong for TV (over 110 / under −20 IRE)")
    form.choices(arrayOf("Off", "Safe colour"), if (clip.safeColor) 1 else 0) {
        clip.safeColor = it == 1
        refreshRecorder()
    }
    liveDialog(form, "Colour correction", before)
}

internal fun StudioActivity.chromaDialog() {
    val clip = selectedVideoClip() ?: return
    if (clip.assetId == -1) {
        toast("Select a video or photo clip")
        return
    }
    showClip(clip, clip.duration / 2)
    val before = project.state()
    clip.key = "Chroma"
    refreshRecorder()
    val form = Form(this)
    var pick = false
    form.label("Key colour")
    form.choices(arrayOf("Green", "Blue"), -1) {
        clip.keyColor = if (it == 0) 0xFF00C000.toInt() else 0xFF0040C0.toInt()
        refreshRecorder()
    }
    form.button("◉ Pick colour from video") {
        pick = true
        form.close()
    }
    form.slider("Similarity", 0.05f, 0.9f, clip.keyTolerance, percent) { clip.keyTolerance = it; refreshRecorder() }
    form.slider("Smoothness", 0f, 0.6f, clip.keySoft, percent) { clip.keySoft = it; refreshRecorder() }
    form.slider("Spill removal", 0f, 1f, clip.keySpill, percent) { clip.keySpill = it; refreshRecorder() }
    form.button("Remove key") {
        clip.key = "None"
        form.close()
    }
    form.label("Tip: keep the green-screen clip on V2 and the background on V1.")
    form.show("Chroma key") { keep ->
        if (!keep) project.restore(before)
        else if (!before.sameAs(project.state())) project.remember(before)
        changed()
        if (keep && pick) {
            pickingClipId = clip.id
            view<TextView>(R.id.recorderTitle).text = "RECORDER  •  TAP THE BACKGROUND COLOUR"
        }
    }
}

/** Reads the colour of the clip under the finger, without the key applied. */
internal fun StudioActivity.pickColour(x: Float, y: Float) {
    val id = pickingClipId
    pickingClipId = -1
    view<TextView>(R.id.recorderTitle).text = "RECORDER"
    val scene = project.scene()
    val clip = scene.clips.firstOrNull { it.id == id } ?: return
    val raw = clip.copy(key = "None", filter = "None", fx = "None", transition = "None", brightness = 0f,
        contrast = 1f, saturation = 1f, hue = 0f, red = 1f, green = 1f, blue = 1f, blend = "Normal", opacity = 1f,
        maskShape = "None", shadowAmount = 0f, midAmount = 0f, highAmount = 0f, curve0 = 0f, curve1 = 0.25f,
        curve2 = 0.5f, curve3 = 0.75f, curve4 = 1f, keys = listOf(clip.lookAt(timeline.playhead - clip.start).copy(opacity = 1f)))
    val alone = Scene(listOf(raw), scene.assets, scene.volume, scene.muted, aspect = scene.aspect, nested = scene.nested)
    val time = Math.max(clip.start, Math.min(timeline.playhead, clip.end - 0.02f))
    recorder.grab(alone, time, 640) { picture ->
        val live = project.clip(id)
        if (picture != null && live != null) {
            val px = Math.min(picture.width - 1, (x * picture.width).toInt())
            val py = Math.min(picture.height - 1, (y * picture.height).toInt())
            project.remember()
            live.keyColor = picture.getPixel(px, py)
            live.key = "Chroma"
            changed()
            chromaDialog()
        }
    }
}

private fun StudioActivity.lumaDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, clip.duration / 2)
    val before = project.state()
    if (clip.key != "Luma") clip.keyTolerance = 0.3f
    clip.key = "Luma"
    refreshRecorder()
    val form = Form(this)
    form.slider("Threshold", 0f, 1f, clip.keyTolerance, percent) { clip.keyTolerance = it; refreshRecorder() }
    form.slider("Smoothness", 0f, 0.6f, clip.keySoft, percent) { clip.keySoft = it; refreshRecorder() }
    form.choices(arrayOf("Remove dark", "Remove bright"), if (clip.keyInvert) 1 else 0) {
        clip.keyInvert = it == 1
        refreshRecorder()
    }
    form.button("Remove key") {
        clip.key = "None"
        form.close()
    }
    liveDialog(form, "Luminance key", before)
}

internal fun StudioActivity.layouterDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, clip.duration / 2)
    val before = project.state()
    val form = Form(this)
    fun slider(name: String, min: Float, max: Float, value: Float, set: (Float) -> Unit) {
        form.slider(name, min, max, value, percent) {
            set(it)
            refreshRecorder()
        }
    }
    if (clip.keys.isNotEmpty()) {
        form.label("This clip has keyframes; they set position, scale, rotation and opacity.")
        form.button("Remove keyframes") {
            clip.keys = emptyList()
            form.close()
        }
    }
    slider("Scale", 0.1f, 3f, clip.scale) { clip.scale = snap(it, 1f) }
    slider("Position X", -1f, 1f, clip.x) { clip.x = snap(it, 0f) }
    slider("Position Y", -1f, 1f, clip.y) { clip.y = snap(it, 0f) }
    form.slider("Rotation", -180f, 180f, clip.rotation, { v -> Math.round(v).toString() + "°" }) {
        clip.rotation = if (Math.abs(it) < 3f) 0f else it
        refreshRecorder()
    }
    slider("Opacity", 0f, 1f, clip.opacity) { clip.opacity = it }
    slider("Crop left", 0f, 0.9f, clip.cropL) { clip.cropL = it }
    slider("Crop right", 0f, 0.9f, clip.cropR) { clip.cropR = it }
    slider("Crop top", 0f, 0.9f, clip.cropT) { clip.cropT = it }
    slider("Crop bottom", 0f, 0.9f, clip.cropB) { clip.cropB = it }
    slider("Border", 0f, 1f, clip.border) { clip.border = it }
    form.label("Shadow")
    form.choices(arrayOf("Off", "On"), if (clip.shadow) 1 else 0) { clip.shadow = it == 1; refreshRecorder() }
    liveDialog(form, "Layouter", before)
}

internal fun StudioActivity.addTitle(style: String) {
    val free = (0 until VIDEO_TRACKS).filter { !project.locked[it] }
    if (free.isEmpty()) {
        toast("All video tracks are locked")
        return
    }
    stopAll()
    val before = project.state()
    val at = timeline.playhead
    val length = StudioPrefs.title(this)
    // the top track that is empty here, otherwise the next gap
    val track = free.firstOrNull { project.freeStart(it, at, length) == at } ?: free[0]
    val start = project.freeStart(track, at, length)
    val clip = Clip(project.newClipId(), -1, track, start, length, title = "My Title", titleStyle = style)
    when (style) {
        "Lower Third" -> {
            clip.size = 0.09f
            clip.posY = 0.84f
        }
        "Gold Title" -> clip.color = 0xFFFFD56A.toInt()
    }
    project.clips.add(clip)
    timeline.selectedId = clip.id
    if (at < start || at >= clip.end) timeline.playhead = start
    changed()
    titleDialog(clip, before)
}

internal fun StudioActivity.editSelectedTitle() {
    val clip = selectedClip() ?: return
    if (clip.assetId != -1) {
        toast("Select a title on the timeline first")
        return
    }
    showClip(clip, clip.duration / 2)
    titleDialog(clip, project.state())
}

private fun StudioActivity.titleDialog(clip: Clip, before: State) {
    val form = Form(this)
    form.label("Text")
    form.textField(clip.title) { clip.title = it; refreshRecorder() }
    form.label("Font")
    lateinit var fontButton: android.widget.TextView
    fontButton = form.button("Font: " + Fonts.label(clip.font) + "  ▸") {
        fontPicker(clip.font) { picked ->
            clip.font = picked
            fontButton.text = "Font: " + Fonts.label(picked) + "  ▸"
            refreshRecorder()
        }
    }
    form.label("Colour")
    form.swatches(clip.color) { clip.color = it; clip.look = ""; refreshRecorder() }
    form.slider("Size", 0.05f, 0.4f, clip.size, percent) { clip.size = it; refreshRecorder() }
    form.slider("Position X", 0f, 1f, clip.posX, percent) { clip.posX = it; refreshRecorder() }
    form.slider("Position Y", 0f, 1f, clip.posY, percent) { clip.posY = it; refreshRecorder() }
    form.label("Animation")
    val motions = arrayOf("None", "Fade", "Roll Up", "Crawl Left")
    form.choices(motions, motions.indexOf(clip.motion)) { clip.motion = motions[it]; refreshRecorder() }
    form.label("Outline / Box")
    form.choices(arrayOf("Plain", "Outline", "Box"), if (clip.boxed) 2 else if (clip.outline) 1 else 0) {
        clip.outline = it == 1
        clip.boxed = it == 2
        refreshRecorder()
    }
    liveDialog(form, "Title", before)
}

internal fun StudioActivity.mixerDialog() {
    stopAll()
    val before = project.state()
    val form = Form(this)
    val side = { v: Float -> if (Math.abs(v) < 0.03f) "Centre" else if (v < 0) "L " + Math.round(-v * 100) else "R " + Math.round(v * 100) }
    form.slider("Master", 0f, 2f, project.master, percent) { project.master = snap(it, 1f) }
    for (i in 0 until AUDIO_TRACKS) {
        if (!project.present[A1 + i]) continue
        val name = "A" + (i + 1)
        form.slider("$name volume", 0f, 2f, project.trackVolume[i], percent) { project.trackVolume[i] = snap(it, 1f) }
        form.slider("$name pan", -1f, 1f, project.trackPan[i], side) { project.trackPan[i] = snap(it, 0f) }
        form.choices(arrayOf("$name On", "$name Mute"), if (project.trackMuted[i]) 1 else 0) {
            project.trackMuted[i] = it == 1
        }
    }
    liveDialog(form, "Audio mixer", before)
}

private fun StudioActivity.soundClip(): Clip? {
    val clip = selectedClip() ?: return null
    if (project.asset(clip.assetId)?.hasAudio != true || clip.frozen) {
        toast("This clip has no sound")
        return null
    }
    return clip
}

internal fun StudioActivity.clipAudioDialog() {
    val clip = soundClip() ?: return
    stopAll()
    val before = project.state()
    val form = Form(this)
    form.slider("Volume", 0f, 2f, clip.volume, percent) { clip.volume = it }
    val longest = Math.min(5f, clip.duration)
    form.slider("Fade In", 0f, longest, Math.min(clip.fadeIn, longest), seconds) { clip.fadeIn = it }
    form.slider("Fade Out", 0f, longest, Math.min(clip.fadeOut, longest), seconds) { clip.fadeOut = it }
    form.choices(arrayOf("Sound On", "Mute"), if (clip.muted) 1 else 0) { clip.muted = it == 1 }
    liveDialog(form, "Clip audio", before)
}

internal fun StudioActivity.audioFilterDialog() {
    val clip = soundClip() ?: return
    stopAll()
    val before = project.state()
    val form = Form(this)
    form.slider("Bass", -12f, 12f, clip.bass, decibels) { clip.bass = if (Math.abs(it) < 0.5f) 0f else it }
    form.slider("Treble", -12f, 12f, clip.treble, decibels) { clip.treble = if (Math.abs(it) < 0.5f) 0f else it }
    form.slider("Compressor", 0f, 1f, clip.compressor, percent) { clip.compressor = it }
    form.slider("Noise gate", 0f, 1f, clip.gate, percent) { clip.gate = it }
    form.slider("Pan", -1f, 1f, clip.pan, { v -> Math.round(v * 100).toString() }) { clip.pan = snap(it, 0f) }
    form.label("Low cut (removes rumble)")
    form.choices(arrayOf("Off", "On"), if (clip.lowCut) 1 else 0) { clip.lowCut = it == 1 }
    form.label("High cut (removes hiss)")
    form.choices(arrayOf("Off", "On"), if (clip.highCut) 1 else 0) { clip.highCut = it == 1 }
    liveDialog(form, "Audio filters", before)
}

/** Sets the clip volume so its loudest moment is just below full level. */
private fun StudioActivity.normalize() {
    val clip = soundClip() ?: return
    val asset = project.asset(clip.assetId) ?: return
    val peaks = AudioCache.peaks(asset)
    if (peaks == null) {
        toast("The sound is still loading")
        return
    }
    val from = Math.max(0, (clip.offset * 50).toInt())
    val to = Math.min(peaks.size, ((clip.offset + clip.duration * clip.speed) * 50).toInt() + 1)
    var max = 0f
    for (i in from until to) max = Math.max(max, peaks[i])
    if (max < 0.005f) {
        toast("This part is silent")
        return
    }
    stopAll()
    project.remember()
    clip.volume = Math.min(2f, 0.95f / max)
    changed()
    toast("Volume set to " + Math.round(clip.volume * 100) + "%")
}

internal fun StudioActivity.askName(title: String, value: String, done: (String) -> Unit) {
    val input = EditText(this)
    input.setText(value)
    input.setSingleLine()
    input.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
    input.selectAll()
    AlertDialog.Builder(this)
        .setTitle(title)
        .setView(input)
        .setPositiveButton("OK") { _: DialogInterface, _: Int ->
            val name = input.text.toString().trim().replace(Regex("[^\\p{L}\\p{N} _.-]"), "_")
            if (name.isNotEmpty()) done(name)
        }
        .setNegativeButton("Cancel", null)
        .show()
}
