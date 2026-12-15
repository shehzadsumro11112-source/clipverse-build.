package com.clipverse.app.studio

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.LinearLayout

/* Keyframes, mask, colour wheels and curve, 3D, trim modes, markers and project settings. */

private val percent = { v: Float -> Math.round(v * 100).toString() + "%" }
private val seconds = { v: Float -> String.format(java.util.Locale.US, "%.2fs", v) }
private val degrees = { v: Float -> Math.round(v).toString() + "°" }

/** Time slider shared by the keyframe dialogs; [moved] gets the clip-local time. */
private fun StudioActivity.timeSlider(form: Form, clip: Clip, moved: (Float) -> Unit): () -> Float {
    val last = Math.max(0f, clip.duration - 0.04f)
    var local = Math.max(0f, Math.min(last, timeline.playhead - clip.start))
    form.slider("Time in clip", 0f, Math.max(0.05f, last), local, seconds) {
        local = Math.min(last, it)
        timeline.playhead = clip.start + local
        timeline.keepPlayheadVisible()
        refreshRecorder()
        moved(local)
    }
    return { local }
}

internal fun StudioActivity.keyframeDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, 0f)
    val before = project.state()
    val form = Form(this)
    val count = form.label("")
    val setters = ArrayList<(Key) -> Unit>()
    fun showKey(t: Float) {
        val look = clip.lookAt(t)
        for (s in setters) s(look)
        count.text = "Keyframes: " + clip.keys.size
    }
    val time = timeSlider(form, clip) { showKey(it) }
    fun change(edit: (Key) -> Key) {
        val t = time()
        clip.keys = withKey(clip.keys, edit(clip.lookAt(t).copy(t = t)))
        count.text = "Keyframes: " + clip.keys.size
        refreshRecorder()
    }
    fun slider(name: String, min: Float, max: Float, unit: (Float) -> String, get: (Key) -> Float, set: (Key, Float) -> Key) {
        val move = form.slider(name, min, max, get(clip.lookAt(time())), unit) { v -> change { set(it, v) } }
        setters.add { k: Key -> move(get(k)) }
    }
    slider("Position X", -1f, 1f, percent, { it.x }) { k, v -> k.copy(x = v) }
    slider("Position Y", -1f, 1f, percent, { it.y }) { k, v -> k.copy(y = v) }
    slider("Scale", 0.05f, 3f, percent, { it.scale }) { k, v -> k.copy(scale = v) }
    slider("Rotation", -360f, 360f, degrees, { it.rotation }) { k, v -> k.copy(rotation = v) }
    slider("Opacity", 0f, 1f, percent, { it.opacity }) { k, v -> k.copy(opacity = v) }
    form.button("◆ Add keyframe here") { change { it } }
    form.button("✕ Delete keyframe here") {
        val t = time()
        clip.keys = clip.keys.filter { Math.abs(it.t - t) > 0.1f }
        showKey(t)
        refreshRecorder()
    }
    form.button("Remove all keyframes") {
        clip.keys = emptyList()
        showKey(time())
        refreshRecorder()
    }
    form.label("Set the time, then move a slider: a keyframe is made there.")
    showKey(time())
    liveDialog(form, "Keyframes", before)
}

internal fun StudioActivity.volumeKeyDialog() {
    val clip = selectedClip() ?: return
    if (project.asset(clip.assetId)?.hasAudio != true || clip.frozen) {
        toast("This clip has no sound")
        return
    }
    showClip(clip, 0f)
    val before = project.state()
    val form = Form(this)
    val count = form.label("")
    var move: (Float) -> Unit = {}
    fun level(t: Float) = if (clip.volumeKeys.isEmpty()) 1f else pointAt(clip.volumeKeys, t).x
    fun showPoint(t: Float) {
        move(level(t))
        count.text = "Volume points: " + clip.volumeKeys.size
    }
    val time = timeSlider(form, clip) { showPoint(it) }
    move = form.slider("Volume here", 0f, 2f, level(time()), percent) {
        clip.volumeKeys = withPoint(clip.volumeKeys, Point(time(), it))
        count.text = "Volume points: " + clip.volumeKeys.size
    }
    form.button("✕ Delete point here") {
        val t = time()
        clip.volumeKeys = clip.volumeKeys.filter { Math.abs(it.t - t) > 0.1f }
        showPoint(t)
    }
    form.button("Remove all points") {
        clip.volumeKeys = emptyList()
        showPoint(time())
    }
    showPoint(time())
    liveDialog(form, "Volume keyframes", before)
}

internal fun StudioActivity.crossfadeDialog() {
    val clip = selectedClip() ?: return
    if (project.scene().previous(clip) == null) {
        toast("Select the second of two touching clips")
        return
    }
    stopAll()
    val before = project.state()
    val form = Form(this)
    form.slider("Audio crossfade", 0f, Math.min(4f, clip.duration), clip.crossfade, seconds) {
        clip.crossfade = if (it < 0.05f) 0f else it
    }
    form.label("The sound of the clip before fades out while this one fades in.")
    liveDialog(form, "Crossfade", before)
}

internal fun StudioActivity.maskDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, clip.duration / 2)
    val before = project.state()
    val adjustment = project.asset(clip.assetId)?.isAdjustment() == true
    if (clip.maskShape == "None") {
        clip.maskShape = "Ellipse"
        // on an adjustment clip a new mask only picks the area that changes
        if (adjustment) clip.maskEffect = "Cut Out"
    }
    refreshRecorder()
    val form = Form(this)
    fun update(change: () -> Unit) {
        change()
        refreshRecorder()
    }
    val shapes = arrayOf("Rectangle", "Ellipse")
    form.choices(shapes, shapes.indexOf(clip.maskShape)) { update { clip.maskShape = shapes[it] } }
    if (adjustment) form.label("Adjustment clip: only this area of the tracks under it changes. Effect (extra):")
    else form.label("Effect")
    val effectNames = if (adjustment) MASK_EFFECTS.map { if (it == "Cut Out") "None (area only)" else it }.toTypedArray() else MASK_EFFECTS
    form.choices(effectNames, MASK_EFFECTS.indexOf(clip.maskEffect)) { update { clip.maskEffect = MASK_EFFECTS[it] } }
    form.choices(arrayOf("Inside", "Outside"), if (clip.maskOutside) 1 else 0) { update { clip.maskOutside = it == 1 } }
    if (clip.maskKeys.isEmpty()) {
        form.slider("Centre X", 0f, 1f, clip.maskX, percent) { update { clip.maskX = it } }
        form.slider("Centre Y", 0f, 1f, clip.maskY, percent) { update { clip.maskY = it } }
    } else {
        form.button("Stop following (remove tracking)") {
            clip.maskKeys = emptyList()
            form.close()
        }
    }
    form.slider("Width", 0.02f, 1f, clip.maskW, percent) { update { clip.maskW = it } }
    form.slider("Height", 0.02f, 1f, clip.maskH, percent) { update { clip.maskH = it } }
    form.slider("Soft edge", 0f, 1f, clip.maskFeather, percent) { update { clip.maskFeather = it } }
    form.label("Fill colour (for the Colour effect)")
    form.swatches(clip.maskColor) { update { clip.maskColor = it } }
    form.button("Remove mask") {
        clip.maskShape = "None"
        clip.maskKeys = emptyList()
        form.close()
    }
    liveDialog(form, "Mask", before)
}

internal fun StudioActivity.trackMatte() {
    val clip = selectedVideoClip() ?: return
    if (clip.track == 0 || project.scene().clipAt(clip.track - 1, clip.start + 0.01f) == null &&
        project.scene().clipAt(clip.track - 1, clip.start + clip.duration / 2) == null) {
        toast("Put a title or black-and-white clip on the track above first")
        return
    }
    project.remember()
    clip.key = "Matte"
    showClip(clip, clip.duration / 2)
    toast("The clip above is now the matte")
}

internal fun StudioActivity.threeWayDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, clip.duration / 2)
    val before = project.state()
    val form = Form(this)
    fun part(name: String, hue: Float, amount: Float, setHue: (Float) -> Unit, setAmount: (Float) -> Unit) {
        form.slider("$name colour", 0f, 360f, hue, degrees) {
            setHue(it)
            refreshRecorder()
        }
        form.slider("$name amount", 0f, 1f, amount, percent) {
            setAmount(it)
            refreshRecorder()
        }
    }
    form.label("Colour: 0° red, 60° yellow, 120° green, 240° blue")
    part("Shadows", clip.shadowHue, clip.shadowAmount, { clip.shadowHue = it }, { clip.shadowAmount = it })
    part("Midtones", clip.midHue, clip.midAmount, { clip.midHue = it }, { clip.midAmount = it })
    part("Highlights", clip.highHue, clip.highAmount, { clip.highHue = it }, { clip.highAmount = it })
    liveDialog(form, "3-Way colour", before)
}

/** Draws the tone curve of a clip. */
private class CurveView(context: Context, private val clip: Clip) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF1B1B1D.toInt())
        val w = width.toFloat()
        val h = height.toFloat()
        paint.strokeWidth = 1f
        paint.color = 0xFF44464C.toInt()
        for (i in 1..3) {
            canvas.drawLine(w * i / 4, 0f, w * i / 4, h, paint)
            canvas.drawLine(0f, h * i / 4, w, h * i / 4, paint)
        }
        val v = floatArrayOf(clip.curve0, clip.curve1, clip.curve2, clip.curve3, clip.curve4)
        paint.color = 0xFFE5B94E.toInt()
        paint.strokeWidth = 2 * resources.displayMetrics.density
        for (i in 0..3) canvas.drawLine(w * i / 4, h * (1 - v[i]), w * (i + 1) / 4, h * (1 - v[i + 1]), paint)
        for (i in 0..4) canvas.drawCircle(w * i / 4, h * (1 - v[i]), 3 * resources.displayMetrics.density, paint)
    }
}

internal fun StudioActivity.curveDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, clip.duration / 2)
    val before = project.state()
    val form = Form(this)
    val curve = CurveView(this, clip)
    form.box.addView(curve, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(110)))
    fun point(name: String, value: Float, set: (Float) -> Unit) {
        form.slider(name, 0f, 1f, value, percent) {
            set(it)
            curve.invalidate()
            refreshRecorder()
        }
    }
    point("Black", clip.curve0) { clip.curve0 = it }
    point("Shadows", clip.curve1) { clip.curve1 = it }
    point("Middle", clip.curve2) { clip.curve2 = it }
    point("Highlights", clip.curve3) { clip.curve3 = it }
    point("White", clip.curve4) { clip.curve4 = it }
    liveDialog(form, "Tone curve", before)
}

internal fun StudioActivity.tiltDialog() {
    val clip = selectedVideoClip() ?: return
    showClip(clip, clip.duration / 2)
    val before = project.state()
    val form = Form(this)
    form.slider("Turn left / right", -70f, 70f, clip.tiltY, degrees) {
        clip.tiltY = if (Math.abs(it) < 2f) 0f else it
        refreshRecorder()
    }
    form.slider("Tip up / down", -70f, 70f, clip.tiltX, degrees) {
        clip.tiltX = if (Math.abs(it) < 2f) 0f else it
        refreshRecorder()
    }
    form.slider("Scale", 0.1f, 2f, clip.scale, percent) {
        clip.scale = it
        refreshRecorder()
    }
    liveDialog(form, "3D layouter", before)
}

/** Slip, slide and roll, one frame or one second at a time. */
internal fun StudioActivity.trimDialog() {
    val clip = selectedClip() ?: return
    stopAll()
    val before = project.state()
    val form = Form(this)
    var mode = 0
    val info = form.label("")
    fun showInfo() {
        info.text = "Start " + timecode(clip.start) + "\nLength " + timecode(clip.duration) +
                "\nSource from " + timecode(clip.offset)
    }
    form.choices(arrayOf("Slip", "Slide", "Roll"), 0) { mode = it }
    fun step(label: String, delta: Float) {
        form.button(label) {
            val id = clip.id
            val live = project.clip(id)
            if (live != null) {
                val done = when (mode) {
                    0 -> project.slip(live, delta)
                    1 -> project.slide(live, delta)
                    else -> project.roll(live, delta)
                }
                if (!done) toast(if (mode == 0) "No more source to slip into"
                    else if (mode == 1) "Slide needs a touching clip on both sides" else "Roll needs a touching clip before")
                showInfo()
                changed()
            }
        }
    }
    step("◀◀  1 second earlier", -1f)
    step("◀  1 frame earlier", -1f / 30f)
    step("1 frame later  ▶", 1f / 30f)
    step("1 second later  ▶▶", 1f)
    form.label("Slip: other part of the source. Slide: move between neighbours. Roll: move the cut before this clip.")
    showInfo()
    liveDialog(form, "Trim modes", before)
}

internal fun StudioActivity.closeGaps() {
    val clip = project.clip(timeline.selectedId)
    val tracks = if (clip != null) intArrayOf(clip.track) else IntArray(TRACKS) { it }
    stopAll()
    val before = project.state()
    var closed = 0
    for (t in tracks) if (!project.locked[t]) closed += project.closeGaps(t)
    if (closed == 0) toast("No gaps found")
    else {
        project.remember(before)
        toast("$closed gap(s) closed")
    }
    changed()
}

internal fun StudioActivity.markerList() {
    if (project.markers.isEmpty()) {
        toast("No markers yet")
        return
    }
    val all = ArrayList(project.markers)
    val shown = ArrayList(all)
    fun line(t: Float) = timecode(t) + "   " + (project.markerNotes[t] ?: "")
    val adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, ArrayList(shown.map { line(it) }))
    val box = android.widget.LinearLayout(this)
    box.orientation = android.widget.LinearLayout.VERTICAL
    val search = android.widget.EditText(this)
    search.hint = "Search marker notes"
    search.isSingleLine = true
    val list = android.widget.ListView(this)
    list.adapter = adapter
    box.addView(search)
    box.addView(list, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, dp(320)))
    search.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) {
            val q = s?.toString()?.trim()?.lowercase() ?: ""
            shown.clear()
            shown.addAll(all.filter { q.isEmpty() || line(it).lowercase().contains(q) })
            adapter.clear()
            adapter.addAll(shown.map { line(it) })
        }
    })
    val dialog = AlertDialog.Builder(this)
        .setTitle("Marker list (" + all.size + ")")
        .setView(box)
        .setNegativeButton("Close", null)
        .create()
    list.setOnItemClickListener { _, _, which, _ ->
        val t = shown[which]
        dialog.dismiss()
        seek(t)
        askName("Marker name", project.markerNotes[t] ?: "") { project.markerNotes[t] = it }
    }
    dialog.show()
}

internal val ASPECT_NAMES = arrayOf("16:9  (YouTube)", "9:16  (Shorts / Reels)", "1:1  (Square)", "4:5  (Feed)", "4:3", "21:9  (Cinema)")
internal val ASPECTS = floatArrayOf(16f / 9f, 9f / 16f, 1f, 4f / 5f, 4f / 3f, 21f / 9f)

internal fun StudioActivity.aspectDialog() {
    AlertDialog.Builder(this)
        .setTitle("Project frame")
        .setItems(ASPECT_NAMES) { _: DialogInterface, which: Int ->
            stopAll()
            project.aspect = ASPECTS[which]
            refreshPlayer()
            changed()
            toast("Frame: " + ASPECT_NAMES[which])
        }
        .show()
}

/** Width and height of the frame whose shorter side is [short] pixels. */
internal fun frameSize(aspect: Float, short: Int, maxLong: Int = 3840): IntArray {
    val ratio = if (aspect >= 1f) aspect else 1f / aspect
    var long = (Math.round(short * ratio) / 2) * 2
    var side = short
    if (long > maxLong) {
        long = maxLong
        side = (Math.round(long / ratio) / 2) * 2
    }
    return if (aspect >= 1f) intArrayOf(long, side) else intArrayOf(side, long)
}
