package com.clipverse.app.studio

import com.clipverse.app.R
import android.app.AlertDialog
import android.app.Dialog
import android.content.DialogInterface
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/* Multicam: watch up to four cameras together and tap the one to show. */

internal fun StudioActivity.multicam() {
    val videos = project.assets.filter { it.type == VIDEO }
    if (videos.size < 2) {
        toast("Import at least two videos of the same event")
        return
    }
    val names = videos.map { it.name }.toTypedArray()
    val ticked = BooleanArray(videos.size)
    AlertDialog.Builder(this)
        .setTitle("Cameras (2 to 4) — the first gives the sound")
        .setMultiChoiceItems(names, ticked) { _: DialogInterface, which: Int, on: Boolean -> ticked[which] = on }
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Next") { _: DialogInterface, _: Int ->
            val cameras = videos.filterIndexed { i, _ -> ticked[i] }
            if (cameras.size < 2 || cameras.size > 4) toast("Choose 2, 3 or 4 videos")
            else askSync(cameras)
        }
        .show()
}

private fun StudioActivity.askSync(cameras: List<Asset>) {
    AlertDialog.Builder(this)
        .setTitle("Line up the cameras")
        .setItems(arrayOf("By sound (automatic)", "All start together")) { _: DialogInterface, which: Int ->
            if (which == 1) multicamScreen(cameras, List(cameras.size) { 0f })
            else analyse("Matching sound…", { progress, _ ->
                val peaks = cameras.mapIndexed { i, a ->
                    AudioCache.prepare(applicationContext, a)
                    progress(100 * (i + 1) / cameras.size)
                    AudioCache.peaks(a)
                }
                val base = peaks[0]
                peaks.map { other ->
                    if (base == null || other == null) 0f else soundOffset(base, other, 1500) / 50f
                }
            }) { offsets -> multicamScreen(cameras, offsets) }
        }
        .show()
}

private fun StudioActivity.multicamScreen(cameras: List<Asset>, offsets: List<Float>) {
    stopAll()
    player.releaseDecoders()
    recorder.releaseDecoders()
    val length = cameras[0].duration
    val cuts = ArrayList<Pair<Float, Int>>()
    cuts.add(0f to 0)
    var time = 0f
    var playing = false
    var startedAt = 0L
    val sound = AudioPlayer()

    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.setBackgroundColor(0xFF111113.toInt())
    val views = ArrayList<PreviewView>()
    val labels = ArrayList<TextView>()
    val scenes = cameras.mapIndexed { i, a ->
        val clip = Clip(-100 - i, a.id, V1, 0f, length, offsets[i])
        Scene(listOf(clip), mapOf(a.id to a), FloatArray(AUDIO_TRACKS) { 1f }, BooleanArray(AUDIO_TRACKS),
            aspect = project.aspect, proxy = project.useProxy)
    }
    val audioScene = Scene(listOf(Clip(-99, cameras[0].id, V1, 0f, length)), mapOf(cameras[0].id to cameras[0]),
        FloatArray(AUDIO_TRACKS) { 1f }, BooleanArray(AUDIO_TRACKS))
    val clock = TextView(this)

    fun activeAt(t: Float) = cuts.last { it.first <= t + 0.001f }.second

    fun refresh() {
        val active = activeAt(time)
        for (i in views.indices) {
            views[i].show(scenes[i], Math.min(time, length - 0.02f))
            labels[i].setTextColor(if (i == active) 0xFFFF4B4B.toInt() else 0xFFE4E4E6.toInt())
            labels[i].text = (if (i == active) "● " else "") + (i + 1) + ". " + cameras[i].name
        }
        clock.text = timecode(time) + "   cuts: " + (cuts.size - 1)
    }

    fun pick(camera: Int) {
        // a new choice replaces whatever was recorded from here on
        val keep = cuts.filter { it.first < time - 0.05f }
        cuts.clear()
        cuts.addAll(keep)
        if (cuts.isEmpty() || cuts.last().second != camera) cuts.add((if (cuts.isEmpty()) 0f else time) to camera)
        refresh()
    }

    var row: LinearLayout? = null
    for (i in cameras.indices) {
        if (i % 2 == 0) {
            val r = LinearLayout(this)
            root.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            row = r
        }
        val cell = LinearLayout(this)
        cell.orientation = LinearLayout.VERTICAL
        cell.setPadding(dp(2), dp(2), dp(2), dp(2))
        val view = PreviewView(this, null)
        view.onTouchFrame = { _, _, action -> if (action == MotionEvent.ACTION_DOWN) pick(i) }
        cell.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val label = TextView(this)
        label.textSize = 10f
        label.setSingleLine()
        label.gravity = Gravity.CENTER
        cell.addView(label)
        views.add(view)
        labels.add(label)
        row?.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
    }

    val bar = LinearLayout(this)
    bar.setGravity(Gravity.CENTER_VERTICAL)
    bar.setBackgroundColor(0xFF333438.toInt())
    fun button(text: String, onClick: (TextView) -> Unit): TextView {
        val b = TextView(this)
        b.text = text
        b.textSize = 12f
        b.gravity = Gravity.CENTER
        b.setTextColor(0xFFE4E4E6.toInt())
        b.setBackgroundResource(R.drawable.studio_btn)
        b.setPadding(dp(14), dp(8), dp(14), dp(8))
        b.setOnClickListener { onClick(b) }
        bar.addView(b)
        return b
    }
    val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    val playButton = button("▶ Play") { }
    val ticker = object : Runnable {
        override fun run() {
            if (!playing) return
            time = sound.position()
            val wall = (SystemClock.uptimeMillis() - startedAt) / 1000f
            if (time >= length || wall > length + 3f) {
                time = length
                playing = false
                sound.stop()
                playButton.text = "▶ Play"
            }
            refresh()
            if (playing) handler.postDelayed(this, 80)
        }
    }
    fun pause() {
        playing = false
        handler.removeCallbacks(ticker)
        sound.stop()
        playButton.text = "▶ Play"
    }
    pauseMulticam = { pause() }
    playButton.setOnClickListener {
        if (playing) pause()
        else {
            if (time >= length - 0.05f) time = 0f
            playing = true
            startedAt = SystemClock.uptimeMillis() - (time * 1000).toLong()
            sound.start(audioScene, time)
            playButton.text = "❚❚ Pause"
            handler.post(ticker)
        }
    }
    button("|◀ Start") {
        pause()
        time = 0f
        refresh()
    }
    clock.textSize = 11f
    clock.setTextColor(0xFFE5B94E.toInt())
    clock.gravity = Gravity.CENTER
    bar.addView(clock, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    button("Cancel") { dialog.dismiss() }
    button("✓ Put on Timeline") {
        pause()
        if (project.locked[V1]) toast("V1 is locked")
        else {
            val at = timeline.playhead
            project.remember()
            val made = project.multicam(cameras, offsets, cuts, length, at)
            dialog.dismiss()
            seek(at)
            changed()
            toast("$made clip(s) placed on V1")
        }
    }
    root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)))

    dialog.setContentView(root)
    dialog.setOnDismissListener {
        pause()
        pauseMulticam = null
        for (v in views) v.shutdown()
        refreshPlayer()
        refreshRecorder()
    }
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    dialog.show()
    root.post { refresh() }
}
