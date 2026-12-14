package com.clipverse.app.studio

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import com.clipverse.app.R

/* Touch editing of pictures on the Recorder, the big preview, portrait and adding videos on top. */

internal const val PICK_GALLERY = 13
internal const val PICK_LAYER = 14

/** Moves, sizes and turns the picture or title under the fingers. */
internal class LayerEditor(private val app: StudioActivity, private val snap: Boolean = true) : PreviewView.Editor {
    private var id = -1
    private var start: Clip? = null
    private var from = Placement(0f, 0f, 1f, 0f)
    private var before: State? = null
    private var cx = 0f
    private var cy = 0f
    private var w = 1f
    private var h = 1f

    override fun touchable(scene: Scene, time: Float): List<Clip> =
        if (app.recorderPlaying) emptyList()
        else (0 until VIDEO_TRACKS).mapNotNull { if (scene.hidden[it] || app.project.locked[it]) null else scene.clipAt(it, time) }

    override fun selected() = app.timeline.selectedId

    override fun select(clipId: Int) {
        app.timeline.selectedId = clipId
        app.timeline.invalidate()
    }

    override fun begin(clipId: Int, cx: Float, cy: Float, w: Float, h: Float): Boolean {
        val clip = app.project.clip(clipId) ?: return false
        if (app.project.locked[clip.track] || !isVideoTrack(clip.track)) return false
        if (app.recorderPlaying) app.stopAll()
        id = clipId
        this.cx = cx
        this.cy = cy
        this.w = w
        this.h = h
        before = app.project.state()
        start = clip.copy()
        from = if (clip.assetId == -1) Placement(clip.posX, clip.posY, clip.size, clip.rotation)
        else clip.lookAt(app.timeline.playhead - clip.start).let { Placement(it.x, it.y, it.scale, it.rotation) }
        return true
    }

    override fun change(dx: Float, dy: Float, factor: Float, turn: Float) {
        val clip = app.project.clip(id) ?: return
        val old = start ?: return
        var mx = dx
        var my = dy
        // a plain move clicks into the middle
        if (snap && factor == 1f && turn == 0f) {
            if (Math.abs(cx + mx - w / 2) < w * 0.015f) mx = w / 2 - cx
            if (Math.abs(cy + my - h / 2) < h * 0.015f) my = h / 2 - cy
        }
        if (clip.assetId == -1) {
            clip.posX = Math.max(0f, Math.min(1f, old.posX + mx / w))
            clip.posY = Math.max(0f, Math.min(1f, old.posY + my / h))
            clip.size = Math.max(MIN_TEXT, Math.min(MAX_TEXT, old.size * factor))
        } else {
            var to = place(from, cx, cy, w, h, mx, my, factor, turn)
            if (turn != 0f && Math.abs(to.rotation) < 3f) to = to.copy(rotation = 0f)
            clip.applyPlacement(old, from, to)
        }
        app.refreshRecorder()
    }

    override fun end() {
        val old = before ?: return
        before = null
        start = null
        if (!old.sameAs(app.project.state())) app.project.remember(old)
        app.refreshRecorder()
    }
}

/** The clip the arrow and size buttons work on. */
private fun StudioActivity.placeable(): Clip? {
    val clip = project.clip(timeline.selectedId)
    if (clip == null || !isVideoTrack(clip.track)) {
        toast("Tap a picture on the screen first")
        return null
    }
    if (project.locked[clip.track]) {
        toast(TRACK_NAMES[clip.track] + " is locked")
        return null
    }
    if (timeline.playhead < clip.start || timeline.playhead >= clip.end) {
        timeline.playhead = clip.start
        refreshRecorder()
    }
    return clip
}

/**
 * A button that acts once, or again and again while held, as one undo step. [step] gets the number
 * of steps so far and returns movement (frame fractions), size factor and turn since the press.
 */
@SuppressLint("ClickableViewAccessibility")
private fun StudioActivity.holdButton(id: Int, step: (Int) -> FloatArray) {
    val button = findViewById<View>(id) ?: return
    var count = 0
    var editor: LayerEditor? = null
    var clipId = -1
    var boxX = 0.5f
    var boxY = 0.5f
    var boxW = 1f
    var boxH = 1f
    val w = 1000f * project.aspect
    val h = 1000f
    val repeat = object : Runnable {
        override fun run() {
            val e = editor ?: return
            count++
            val s = step(count)
            e.change(s[0] * w, s[1] * h, s[2], s[3])
            recorder.showBox(clipId, boxX + s[0], boxY + s[1], boxW * s[2], boxH * s[2])
            handler.postDelayed(this, if (count == 1) 350L else 80L)
        }
    }
    button.setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val clip = placeable()
                if (clip != null) {
                    val box = recorder.boxes.firstOrNull { it.id == clip.id }?.box
                    val look = clip.lookAt(timeline.playhead - clip.start)
                    boxX = box?.centerX() ?: if (clip.assetId == -1) clip.posX else 0.5f + look.x
                    boxY = box?.centerY() ?: if (clip.assetId == -1) clip.posY else 0.5f + look.y
                    boxW = box?.width() ?: 1f
                    boxH = box?.height() ?: 1f
                    clipId = clip.id
                    val e = LayerEditor(this, false)
                    if (e.begin(clip.id, boxX * w, boxY * h, w, h)) {
                        v.isPressed = true
                        editor = e
                        count = 0
                        handler.removeCallbacks(repeat)
                        repeat.run()
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                handler.removeCallbacks(repeat)
                editor?.end()
                editor = null
            }
        }
        true
    }
}

private fun StudioActivity.layerStep(step: Int) {
    val clip = placeable() ?: return
    stopAll()
    val before = project.state()
    if (!project.shiftLayer(clip, step)) {
        toast(if (step < 0) "Cannot go further forward (no free layer, or it is locked)" else "Cannot go further back (no free layer, or it is locked)")
        return
    }
    project.remember(before)
    changed()
    toast("Now on " + TRACK_NAMES[clip.track])
}

/** Full frame again, straight and centred. */
private fun StudioActivity.resetPlace() {
    val clip = placeable() ?: return
    stopAll()
    project.remember()
    clip.x = 0f
    clip.y = 0f
    clip.scale = 1f
    clip.rotation = 0f
    clip.keys = emptyList()
    if (clip.assetId == -1) {
        clip.posX = 0.5f
        clip.posY = 0.5f
    }
    changed()
}

private fun StudioActivity.centre() {
    val clip = placeable() ?: return
    stopAll()
    val box = recorder.boxes.firstOrNull { it.id == clip.id }?.box ?: return
    val before = project.state()
    val dx = 0.5f - box.centerX()
    val dy = 0.5f - box.centerY()
    if (clip.assetId == -1) {
        clip.posX += dx
        clip.posY += dy
    } else if (clip.keys.isEmpty()) {
        clip.x += dx
        clip.y += dy
    } else clip.keys = clip.keys.map { it.copy(x = it.x + dx, y = it.y + dy) }
    project.remember(before)
    changed()
}

/** Buttons of the big preview and the other new controls; called whenever the screen is built. */
internal fun StudioActivity.setupPlacing() {
    recorder.editor = LayerEditor(this)
    recorder.picking = { pickingClipId >= 0 || trackingClipId >= 0 }

    val move = 0.01f
    holdButton(R.id.placeLeft) { n -> floatArrayOf(-move * n, 0f, 1f, 0f) }
    holdButton(R.id.placeRight) { n -> floatArrayOf(move * n, 0f, 1f, 0f) }
    holdButton(R.id.placeUp) { n -> floatArrayOf(0f, -move * n, 1f, 0f) }
    holdButton(R.id.placeDown) { n -> floatArrayOf(0f, move * n, 1f, 0f) }
    holdButton(R.id.placeSmaller) { n -> floatArrayOf(0f, 0f, Math.pow(0.95, n.toDouble()).toFloat(), 0f) }
    holdButton(R.id.placeBigger) { n -> floatArrayOf(0f, 0f, Math.pow(1.05, n.toDouble()).toFloat(), 0f) }
    holdButton(R.id.placeTurnLeft) { n -> floatArrayOf(0f, 0f, 1f, -3f * n) }
    holdButton(R.id.placeTurnRight) { n -> floatArrayOf(0f, 0f, 1f, 3f * n) }

    fun click(id: Int, action: () -> Unit) {
        findViewById<View>(id)?.setOnClickListener { action() }
    }
    click(R.id.placeFront) { layerStep(-1) }
    click(R.id.placeBack) { layerStep(1) }
    click(R.id.placeCentre) { centre() }
    click(R.id.placeFull) { resetPlace() }
    click(R.id.placeAdd) { openGallery(true) }
    click(R.id.placePlay) { findViewById<View>(R.id.recPlay).performClick() }
    click(R.id.placeDone) { setBig(false) }
    click(R.id.recBig) { setBig(!bigPreview) }
    click(R.id.tbSize) { setBig(true) }
    click(R.id.tbLayer) { openGallery(true) }

    click(R.id.menuRotate) { togglePortrait() }
    click(R.id.screenPlayer) { showScreen(true) }
    click(R.id.screenRecorder) { showScreen(false) }
    click(R.id.tabBin) { showLower(false) }
    click(R.id.tabEffects) { showLower(true) }
    findViewById<TextView>(R.id.menuRotate)?.text = if (isPortraitNow()) "↻ Landscape" else "↻ Portrait"
    showScreen(playerScreen)
    showLower(effectsTab)
    setBig(bigPreview)
}

// ---------- big preview ----------

private fun StudioActivity.visible(id: Int, on: Boolean) {
    findViewById<View>(id)?.visibility = if (on) View.VISIBLE else View.GONE
}

/** The Recorder fills the screen, with buttons for moving and sizing under it. */
internal fun StudioActivity.setBig(on: Boolean) {
    bigPreview = on
    for (id in intArrayOf(R.id.menuBar, R.id.binPanel, R.id.effectsPanel, R.id.timelineHead, R.id.timeline, R.id.bottomBar)) visible(id, !on)
    visible(R.id.toolbar, !on && !toolbarHidden)
    visible(R.id.statusBar, !on && !toolbarHidden)
    visible(R.id.placeBar, on)
    for (id in intArrayOf(R.id.screenTabs, R.id.lowerTabs, R.id.lowerArea)) visible(id, !on)
    findViewById<TextView>(R.id.recBig)?.text = if (on) "✕" else "⛶"
    if (on) {
        visible(R.id.playerPanel, false)
        visible(R.id.recorderPanel, true)
    } else {
        visible(R.id.playerPanel, true)
        showScreen(playerScreen)
        showLower(effectsTab)
    }
}

// ---------- portrait ----------

internal fun StudioActivity.isPortraitNow() = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

/** Portrait has one screen: the Recorder, or the Player for the clip picked in the bin. */
internal fun StudioActivity.showScreen(player: Boolean) {
    playerScreen = player
    if (findViewById<View>(R.id.screenTabs) == null || bigPreview) return
    visible(R.id.playerPanel, player)
    visible(R.id.recorderPanel, !player)
    findViewById<View>(R.id.screenPlayer)?.isSelected = player
    findViewById<View>(R.id.screenRecorder)?.isSelected = !player
}

/** Portrait shows the Asset Bin and the Effects as two tabs. */
internal fun StudioActivity.showLower(effects: Boolean) {
    effectsTab = effects
    if (findViewById<View>(R.id.lowerTabs) == null || bigPreview) return
    visible(R.id.binPanel, !effects)
    visible(R.id.effectsPanel, effects)
    findViewById<View>(R.id.tabBin)?.isSelected = !effects
    findViewById<View>(R.id.tabEffects)?.isSelected = effects
}

private fun StudioActivity.togglePortrait() {
    val portrait = !isPortraitNow()
    getSharedPreferences("studio", 0).edit().putBoolean("portrait", portrait).apply()
    turnScreen(portrait)
}

internal fun StudioActivity.turnScreen(portrait: Boolean) {
    requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
}

// ---------- videos and photos from the phone ----------

/** ClipVerse's own picker (the one of the app's editor). */
internal fun StudioActivity.openGallery(layer: Boolean) {
    stopAll()
    startActivityForResult(Intent(this, StudioPickerActivity::class.java), if (layer) PICK_LAYER else PICK_GALLERY)
}

internal fun StudioActivity.galleryResult(layer: Boolean, resultCode: Int, data: Intent?) {
    if (resultCode == StudioPickerActivity.USE_PHONE_PICKER) {
        openPicker()
        return
    }
    if (resultCode != android.app.Activity.RESULT_OK || data == null) return
    @Suppress("DEPRECATION")
    val uris: List<Uri> = data.getParcelableArrayListExtra<Uri>(StudioPickerActivity.PICKED) ?: return
    if (layer) importLayers(uris, timeline.playhead) else for (uri in uris) importFile(uri)
}

/** Imports the picked files one after another and lays them over the video, starting at [at]. */
private fun StudioActivity.importLayers(uris: List<Uri>, at: Float) {
    if (uris.isEmpty()) return
    importFile(uris[0], then = { asset ->
        val clip = if (asset == null) null else placeOnTop(asset, at)
        importLayers(uris.drop(1), clip?.end ?: at)
    })
}

internal fun StudioActivity.placeOnTop(asset: Asset, at: Float): Clip? {
    val track = project.layerTrack(at, asset.duration)
    if (track < 0) {
        toast("All video tracks are busy or locked here")
        return null
    }
    stopAll()
    project.remember()
    val clip = Clip(project.newClipId(), asset.id, track, at, asset.duration)
    fun together(c: Clip) = c.assetId != -1 && c.start < clip.end && clip.start < c.end
    // over another picture it starts small, so both are seen
    if (project.clips.any { it.track > track && isVideoTrack(it.track) && together(it) }) clip.scale = 0.5f
    val behind = project.clips.any { it.track < track && together(it) }
    project.clips.add(clip)
    timeline.selectedId = clip.id
    timeline.playhead = at
    timeline.keepPlayheadVisible()
    showScreen(false)
    changed()
    toast(if (behind) "Added on " + TRACK_NAMES[track] + " behind another layer: use ⬆ Front" else "Added on " + TRACK_NAMES[track])
    return clip
}
