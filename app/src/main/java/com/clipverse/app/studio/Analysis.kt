@file:Suppress("DEPRECATION")

package com.clipverse.app.studio

import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import java.io.File

/* Work that has to look through the video first: motion tracker, stabiliser and proxy files. */

/** Runs [work] on a background thread with a progress bar and a Cancel button. */
internal fun <T> StudioActivity.analyse(title: String, work: (progress: (Int) -> Unit, cancelled: () -> Boolean) -> T, done: (T) -> Unit) {
    stopAll()
    player.releaseDecoders()
    recorder.releaseDecoders()
    var stop = false
    val box = LinearLayout(this)
    box.setPadding(dp(24), dp(12), dp(24), dp(4))
    val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
    bar.max = 100
    box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(24)))
    val dialog = AlertDialog.Builder(this)
        .setTitle(title)
        .setView(box)
        .setNegativeButton("Cancel") { _: DialogInterface, _: Int -> stop = true }
        .create()
    dialog.setCancelable(false)
    dialog.show()
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    Thread(Runnable {
        var result: T? = null
        var error: String? = null
        try {
            result = work({ p -> handler.post { bar.progress = p } }, { stop || isDestroyed })
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        } catch (e: OutOfMemoryError) {
            error = "Not enough memory"
        }
        handler.post {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (!isDestroyed) {
                dialog.dismiss()
                val value = result
                refreshPlayer()
                refreshRecorder()
                if (error != null) message(title, "Failed: $error")
                else if (!stop && value != null) done(value)
            }
        }
    }).start()
}

/** Width divided by height of a video as it is shown (rotation included). */
private fun StudioActivity.sourceSize(asset: Asset): IntArray? {
    val uri = asset.uri ?: return null
    val reader = MediaMetadataRetriever()
    return try {
        reader.setDataSource(applicationContext, Uri.parse(uri))
        var w = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
        var h = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
        val turn = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
        if (turn % 180 != 0) {
            val t = w
            w = h
            h = t
        }
        if (w > 0 && h > 0) intArrayOf(w, h) else null
    } catch (e: Exception) {
        null
    } finally {
        reader.release()
    }
}

/** Goes through [clip] and gives each grey picture to [look] with its time inside the clip. */
internal fun StudioActivity.walk(clip: Clip, aspect: Float, side: Int, from: Float, step: Float,
                              progress: (Int) -> Unit, cancelled: () -> Boolean,
                              colour: Boolean = false,
                              look: (Float, IntArray, Int, Int) -> Unit) {
    val raw = clip.cleared()
    val w = if (aspect >= 1f) side else Math.max(32, Math.round(side * aspect))
    val h = if (aspect >= 1f) Math.max(32, Math.round(side / aspect)) else side
    // the whole media list and nested sequences, so a nested sequence clip shows its picture too
    val full = project.scene(false)
    val scene = Scene(listOf(raw), full.assets, FloatArray(AUDIO_TRACKS) { 1f }, BooleanArray(AUDIO_TRACKS), aspect = aspect,
        nested = full.nested)
    val renderer = Renderer(applicationContext, side)
    val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(picture)
    val frame = RectF(0f, 0f, w.toFloat(), h.toFloat())
    val px = IntArray(w * h)
    try {
        var t = from
        while (t < clip.duration - 0.01f && !cancelled()) {
            renderer.render(canvas, frame, scene, clip.start + t)
            picture.getPixels(px, 0, w, 0, 0, w, h)
            look(t, if (colour) px.copyOf() else grey(px, w * h), w, h)
            progress((100 * (t - from) / Math.max(0.1f, clip.duration - from)).toInt())
            t += step
        }
    } finally {
        renderer.release()
    }
}

/** Follows the object at (x, y) from the playhead to the end of the clip. */
internal fun StudioActivity.trackFrom(clipId: Int, x: Float, y: Float) {
    val clip = project.clip(clipId)?.copy() ?: return
    val from = Math.max(0f, Math.min(clip.duration - 0.2f, timeline.playhead - clip.start))
    val aspect = project.aspect
    analyse("Tracking…", { progress, cancelled ->
        val points = ArrayList<Point>()
        var previous: IntArray? = null
        var at = IntArray(2)
        walk(clip, aspect, 320, from, 0.1f, progress, cancelled) { t, picture, w, h ->
            val old = previous
            if (old == null) at = intArrayOf((x * w).toInt(), (y * h).toInt())
            else at = trackPoint(old, picture, w, h, at[0], at[1], 9, 20)
            previous = picture
            points.add(Point(t, at[0].toFloat() / w, at[1].toFloat() / h))
        }
        points
    }) { points -> if (points.size > 1) useTrack(clipId, points) else toast("Clip is too short to track") }
}

/** Asks what should follow the tracked path. */
private fun StudioActivity.useTrack(clipId: Int, points: List<Point>) {
    val source = project.clip(clipId) ?: return
    val above = project.clips.filter {
        it.track < source.track && it.start < source.end && it.end > source.start && !project.locked[it.track]
    }
    val names = ArrayList<String>()
    names.add("Mask on this clip (blur a face or plate)")
    for (c in above) names.add(TRACK_NAMES[c.track] + ": " +
            (if (c.assetId == -1) "Title " + c.title else project.asset(c.assetId)?.name ?: "clip"))
    AlertDialog.Builder(this)
        .setTitle("What should follow?")
        .setItems(names.toTypedArray()) { _: DialogInterface, which: Int ->
            project.remember()
            val live = project.clip(clipId) ?: return@setItems
            if (which == 0) {
                if (live.maskShape == "None") {
                    live.maskShape = "Ellipse"
                    live.maskW = 0.15f
                    live.maskH = 0.25f
                }
                live.maskKeys = points
                timeline.selectedId = live.id
                showClip(live, live.duration / 2)
                maskDialog()
            } else {
                val target = project.clip(above[which - 1].id) ?: return@setItems
                val first = points[0]
                val base = target.lookAt(live.start + first.t - target.start)
                target.keys = points.map {
                    Key(live.start + it.t - target.start, base.x + it.x - first.x, base.y + it.y - first.y,
                        base.scale, base.rotation, base.opacity)
                }
                timeline.selectedId = target.id
                showClip(target, target.duration / 2)
                toast("It now follows the object")
            }
        }
        .show()
}

internal fun StudioActivity.stabilizeClip() {
    val selected = selectedVideoClip() ?: return
    val asset = project.asset(selected.assetId)
    if (asset == null || asset.type != VIDEO || selected.frozen) {
        toast("Select a video clip")
        return
    }
    if (selected.shake.isNotEmpty()) {
        AlertDialog.Builder(this)
            .setTitle("Stabilizer")
            .setMessage("This clip is already stabilized.")
            .setPositiveButton("Remove") { _: DialogInterface, _: Int ->
                project.remember()
                selected.shake = emptyList()
                changed()
            }
            .setNegativeButton("Keep", null)
            .show()
        return
    }
    val clip = selected.copy()
    val projectAspect = project.aspect
    analyse("Stabilizing…", { progress, cancelled ->
        val size = sourceSize(asset)
        val aspect = if (size != null) size[0].toFloat() / size[1] else projectAspect
        val path = ArrayList<Point>()
        var previous: IntArray? = null
        var px = 0f
        var py = 0f
        walk(clip, aspect, 160, 0f, 1f / 15f, progress, cancelled) { t, picture, w, h ->
            val old = previous
            if (old != null) {
                val move = frameShift(old, picture, w, h, 8)
                px += move[0].toFloat() / w
                py += move[1].toFloat() / h
            }
            previous = picture
            path.add(Point(t, px, py))
        }
        // corrections are fractions of the project frame, the picture may be narrower than it
        val scaleX = Math.min(1f, aspect / projectAspect)
        val scaleY = Math.min(1f, projectAspect / aspect)
        stabilize(path, 15).map { Point(it.t, it.x * scaleX, it.y * scaleY) }
    }) { fixes ->
        val live = project.clip(clip.id)
        if (live != null && fixes.size > 1) {
            project.remember()
            live.shake = fixes
            if (live.scale == 1f) live.scale = 1.1f   // hides the moving edges
            showClip(live, live.duration / 2)
            toast("Stabilized (picture zoomed to 110%)")
        }
    }
}

/** Makes a small copy of every imported video; the preview then uses the copies. */
internal fun StudioActivity.createProxies() {
    val videos = project.assets.filter {
        it.type == VIDEO && it.uri != null && !(it.proxy?.let { p -> File(p).exists() } ?: false)
    }
    if (videos.isEmpty()) {
        toast("No imported video needs a proxy")
        return
    }
    val folder = File(filesDir, "studio/proxy")
    folder.mkdirs()
    analyse("Making proxy files…", { progress, cancelled ->
        var made = 0
        var problem = ""
        for ((index, asset) in videos.withIndex()) {
            if (cancelled()) break
            val size = sourceSize(asset) ?: continue
            val short = Math.min(size[0], size[1])
            if (short <= 480) continue
            val w = (size[0] * 360 / short / 2) * 2
            val h = (size[1] * 360 / short / 2) * 2
            val file = File(folder, "proxy_" + System.currentTimeMillis() + ".mp4")
            val clip = Clip(1, asset.id, V1, 0f, asset.duration, muted = true)
            val scene = Scene(listOf(clip), mapOf(asset.id to asset), floatArrayOf(1f, 1f),
                booleanArrayOf(false, false), aspect = w.toFloat() / h)
            var finished = false
            var error: String? = null
            val lock = Object()
            val job = Exporter(applicationContext, scene, w, h,
                { p, _ -> progress((index * 100 + p) / videos.size) },
                { e ->
                    synchronized(lock) {
                        error = e
                        finished = true
                        lock.notifyAll()
                    }
                }, 0f, asset.duration, false, file)
            job.start()
            synchronized(lock) {
                while (!finished && job.isAlive) {
                    if (cancelled()) job.cancelled = true
                    lock.wait(200)
                }
            }
            val failed = error
            if (failed == null && file.length() > 0) {
                asset.proxy = file.absolutePath
                made++
            } else {
                file.delete()
                if (failed != null) problem = failed
            }
        }
        if (made == 0 && problem.isNotEmpty()) throw IllegalStateException(problem)
        made
    }) { made ->
        if (made > 0) {
            project.useProxy = true
            changed()
            toast("$made proxy file(s) ready, proxy mode is on")
        } else toast("These videos are already small")
    }
}
