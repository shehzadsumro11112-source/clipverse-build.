package com.clipverse.app.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream

/* Color Matte, Create Still Image, linking picture and sound, adding tracks and the MIX line. */

// ---------- Color Matte ----------

/** The palette of the colour window, 5 rows of 8. */
val MATTE_PALETTE = intArrayOf(
    0xFF000000.toInt(), 0xFF7A2E00.toInt(), 0xFF4F4A00.toInt(), 0xFF0B4A1A.toInt(), 0xFF0B3C6E.toInt(), 0xFF0A1478.toInt(), 0xFF3B3A8C.toInt(), 0xFF3A3A3A.toInt(),
    0xFFB01E00.toInt(), 0xFFF07A00.toInt(), 0xFF8A8A00.toInt(), 0xFF0E8A3A.toInt(), 0xFF0E8A8A.toInt(), 0xFF1E3CF0.toInt(), 0xFF5A5AB0.toInt(), 0xFF7A7A7A.toInt(),
    0xFFFF3A00.toInt(), 0xFFFF9A00.toInt(), 0xFFA8C800.toInt(), 0xFF2EA86A.toInt(), 0xFF26C8E0.toInt(), 0xFF3C7AF0.toInt(), 0xFF8A2EB0.toInt(), 0xFFA0A0A0.toInt(),
    0xFFFF3AF0.toInt(), 0xFFFFC800.toInt(), 0xFFFFF000.toInt(), 0xFF00C83C.toInt(), 0xFF00D8FF.toInt(), 0xFF1EA0F0.toInt(), 0xFFB04A7A.toInt(), 0xFFD0D0D0.toInt(),
    0xFFFFB0C8.toInt(), 0xFFFFD8A0.toInt(), 0xFFFFF0A0.toInt(), 0xFFC8F0C8.toInt(), 0xFFC8F0F8.toInt(), 0xFFA0D0FF.toInt(), 0xFFD8B8FF.toInt(), 0xFFFFFFFF.toInt()
)

/** Draws a matte: one colour, or 2–4 colours blended along [direction] degrees (0 = left to right). */
fun drawMatte(canvas: Canvas, w: Int, h: Int, colors: IntArray, direction: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    if (colors.size <= 1) {
        canvas.drawColor(if (colors.isEmpty()) Color.BLACK else colors[0])
        return
    }
    val a = Math.toRadians(direction.toDouble())
    val dx = Math.cos(a).toFloat()
    val dy = Math.sin(a).toFloat()
    // the line reaches from corner to corner whatever the angle
    val half = (Math.abs(dx) * w + Math.abs(dy) * h) / 2f
    val cx = w / 2f
    val cy = h / 2f
    paint.shader = LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, colors,
        FloatArray(colors.size) { it / (colors.size - 1f) }, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
}

private fun matteSize(aspect: Float): Pair<Int, Int> =
    if (aspect >= 1f) Pair(1920, Math.round(1920 / aspect)) else Pair(Math.round(1920 * aspect), 1920)

internal fun StudioActivity.colorMatte() {
    val colors = intArrayOf(0xFFFFF000.toInt(), Color.BLACK, Color.BLACK, Color.BLACK)
    var count = 1
    var direction = 0f
    val form = Form(this)
    val preview = ImageView(this)
    val small = matteSize(project.aspect).let { Pair(it.first / 8, it.second / 8) }
    val picture = Bitmap.createBitmap(small.first, small.second, Bitmap.Config.ARGB_8888)
    fun redraw() {
        drawMatte(Canvas(picture), picture.width, picture.height, colors.copyOf(count), direction)
        preview.setImageBitmap(picture)
    }
    val wells = ArrayList<TextView>()
    fun paintWells() {
        for ((i, w) in wells.withIndex()) {
            w.setBackgroundColor(colors[i])
            w.alpha = if (i < count) 1f else 0.25f
        }
    }
    form.label("Colors")
    form.choices(arrayOf("1", "2", "3", "4"), 0) {
        count = it + 1
        paintWells()
        redraw()
    }
    val row = LinearLayout(this)
    for (i in 0 until 4) {
        val well = TextView(this)
        well.gravity = Gravity.CENTER
        well.text = "✎"
        well.setTextColor(Color.WHITE)
        well.setShadowLayer(3f, 0f, 0f, Color.BLACK)
        well.setOnClickListener {
            if (i >= count) {
                count = i + 1
            }
            colorWindow(colors[i]) { picked ->
                colors[i] = picked
                paintWells()
                redraw()
            }
            paintWells()
            redraw()
        }
        wells.add(well)
        val params = LinearLayout.LayoutParams(0, form.dp(40), 1f)
        params.setMargins(form.dp(3), form.dp(3), form.dp(3), form.dp(3))
        row.addView(well, params)
    }
    form.box.addView(row)
    form.slider("Direction", 0f, 360f, 0f, { Math.round(it).toString() + "°" }) {
        direction = Math.round(it).toFloat()
        redraw()
    }
    form.box.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, form.dp(110)))
    preview.scaleType = ImageView.ScaleType.FIT_CENTER
    paintWells()
    redraw()
    sheet("Color Matte", "OK", form) {
        val (w, h) = matteSize(project.aspect)
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawMatte(Canvas(full), w, h, colors.copyOf(count), direction)
        val name = if (count == 1) "Color Matte" else "Color Matte ($count colors)"
        addPicture(full, "matte", name)
    }
}

/** Colour window: palette, red / green / blue sliders and the colour itself. */
internal fun StudioActivity.colorWindow(start: Int, onPick: (Int) -> Unit) {
    var color = start
    val form = Form(this)
    val sample = TextView(this)
    lateinit var setRed: (Float) -> Unit
    lateinit var setGreen: (Float) -> Unit
    lateinit var setBlue: (Float) -> Unit
    fun show() {
        sample.setBackgroundColor(color)
        sample.text = String.format("#%06X", color and 0xFFFFFF)
        sample.setTextColor(if (Color.red(color) + Color.green(color) + Color.blue(color) > 380) Color.BLACK else Color.WHITE)
    }
    for (r in 0 until 5) {
        val row = LinearLayout(this)
        for (c in 0 until 8) {
            val value = MATTE_PALETTE[r * 8 + c]
            val cell = TextView(this)
            cell.setBackgroundColor(value)
            cell.setOnClickListener {
                color = value
                setRed(Color.red(value).toFloat())
                setGreen(Color.green(value).toFloat())
                setBlue(Color.blue(value).toFloat())
                show()
            }
            val params = LinearLayout.LayoutParams(0, form.dp(26), 1f)
            params.setMargins(form.dp(2), form.dp(2), form.dp(2), form.dp(2))
            row.addView(cell, params)
        }
        form.box.addView(row)
    }
    val whole = { v: Float -> Math.round(v).toString() }
    setRed = form.slider("Red", 0f, 255f, Color.red(color).toFloat(), whole) {
        color = Color.rgb(Math.round(it), Color.green(color), Color.blue(color)); show()
    }
    setGreen = form.slider("Green", 0f, 255f, Color.green(color).toFloat(), whole) {
        color = Color.rgb(Color.red(color), Math.round(it), Color.blue(color)); show()
    }
    setBlue = form.slider("Blue", 0f, 255f, Color.blue(color).toFloat(), whole) {
        color = Color.rgb(Color.red(color), Color.green(color), Math.round(it)); show()
    }
    sample.gravity = Gravity.CENTER
    form.box.addView(sample, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, form.dp(40)))
    show()
    sheet("Color", "OK", form) { onPick(color or 0xFF000000.toInt()) }
}

/** Saves a picture into the project and puts it in the Asset Bin (Photo). */
internal fun StudioActivity.addPicture(picture: Bitmap, folder: String, name: String, then: ((Asset?) -> Unit)? = null) {
    try {
        val file = File(studioFolder(this, folder), folder + "_" + stamp() + ".png")
        FileOutputStream(file).use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        importFile(Uri.fromFile(file), name, PHOTO) { asset ->
            if (asset != null) toast("$name is in the Asset Bin (Photo): drag it to the timeline")
            then?.invoke(asset)
        }
    } catch (e: Exception) {
        message(name, "Could not save: " + e.message)
    }
}

// ---------- Create Still Image ----------

/** The Recorder's picture at the playhead becomes a photo in the Asset Bin. */
internal fun StudioActivity.createStill(then: ((Asset?) -> Unit)? = null) {
    if (project.clips.isEmpty()) {
        toast("The timeline is empty")
        return
    }
    stopAll()
    val time = Math.max(0f, Math.min(timeline.playhead, project.length() - 0.02f))
    recorder.grab(project.scene(false), time, 1920) { picture ->
        if (picture == null) toast("Could not make the still image")
        else addPicture(picture, "still", "Still " + timecode(time), then)
    }
}

// ---------- linked picture and sound ----------

internal fun StudioActivity.unlinkSelected() {
    val clip = selectedClip() ?: return
    if (clip.link == 0) {
        toast("This clip is not linked")
        return
    }
    val before = project.state()
    project.unlink(clip)
    project.remember(before)
    changed()
    toast("Unlinked: picture and sound now move on their own")
}

internal fun StudioActivity.linkSelected() {
    val clip = selectedClip() ?: return
    val before = project.state()
    val partner = project.linkWithPartner(clip)
    if (partner == null) {
        toast(if (isVideoTrack(clip.track)) "No sound of this video on an A track to link with" else "No picture of this sound on a V track to link with")
        return
    }
    project.remember(before)
    changed()
    toast("Linked with " + TRACK_NAMES[partner.track] + ": they move, cut and delete together")
}

// ---------- tracks ----------

internal val TRACK_MENU = arrayOf("Add Video Track", "Add Audio Track", "Add Video + Audio Track", "Delete Empty Track…")

internal fun StudioActivity.trackMenu(index: Int) {
    if (index == 3) {
        val empty = project.removableTracks()
        if (empty.isEmpty()) {
            toast("Only added tracks (V5–V8, A5–A8) can be deleted, and only when they are empty")
            return
        }
        list("Delete Empty Track", empty.map { TRACK_NAMES[it] }.toTypedArray()) {
            val before = project.state()
            project.setPresent(empty[it], false)
            project.remember(before)
            changed()
            timeline.invalidate()
            toast(TRACK_NAMES[empty[it]] + " deleted")
        }
        return
    }
    val before = project.state()
    val added = project.addTracks(index != 1, index != 0)
    if (added.isEmpty()) {
        toast("All 8 tracks of this kind are already there")
        return
    }
    project.remember(before)
    changed()
    timeline.showTrack(added[0])
    toast("Added " + added.joinToString(" + ") { TRACK_NAMES[it] })
}

internal fun StudioActivity.showTrackMenu() = list("Tracks", TRACK_MENU) { trackMenu(it) }

// ---------- MIX line ----------

internal fun StudioActivity.toggleMix() {
    timeline.mixMode = !timeline.mixMode
    findViewById<TextView>(com.clipverse.app.R.id.btnMix)?.isSelected = timeline.mixMode
    toast(if (timeline.mixMode) "MIX on: drag a point of the line on a clip (blue = picture, yellow = sound). Hold a point to delete it."
    else "MIX off")
}
