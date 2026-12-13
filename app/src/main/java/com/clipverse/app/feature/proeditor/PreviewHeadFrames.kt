package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * The pictures of every transition for the PREVIEW, read AHEAD of time (like CapCut): when a transition is added, the end of
 * clip 1 ("tail") and the start of clip 2 ("head") are read once in the background (small JPEGs in memory, 25 per second).
 * While the video plays they are just shown - no extra video decoder runs in step with the main video.
 *  - head pictures: used by the GPU effect when the preview runs through the effect pipeline,
 *  - tail + head: used by [TransitionOverlayView], which draws the whole transition ON TOP of the player when the preview has
 *    no effect pipeline (Media3's effect pipeline can freeze the picture at a cut between two clips).
 */
class PreviewHeadFrames(context: Context) : OverlapFrames {
    private val app = context.applicationContext
    private class Pics(val key: String, val frames: List<ByteArray?>)
    private class Job(val key: String, val uri: android.net.Uri, val fromSrcMs: Long, val lenMs: Long, val speed: Float,
                      val flip: Boolean, val aspect: Float, val near: Long)
    private val ready = ConcurrentHashMap<String, Pics>()
    @Volatile private var cuts: List<OverlapCut> = emptyList()
    @Volatile private var tails: Map<Long, Job> = emptyMap()          // cut.nextId -> how to read clip 1's end
    @Volatile var playheadMs: () -> Long = { 0L }
    /** shape of the preview (width / height): clip 1's pictures are cut to it */
    @Volatile var outAspect: Float = 9f / 16f
    private val lock = Object()
    @Volatile private var closed = false
    @Volatile private var lastKey = ""
    @Volatile private var lastBmp: Bitmap? = null

    private val worker = Thread({ loop() }, "transition-frames").apply { priority = Thread.MIN_PRIORITY + 1; isDaemon = true; start() }

    private fun headKey(c: OverlapCut) = "h|${c.uri}|${c.nextRawMs}|${c.lenMs}|${c.speed}"

    /** Call when the clips (and so the transitions) changed. */
    fun update(clips: List<Clip>) {
        val newCuts = overlapCutsOf(clips)
        val t = HashMap<Long, Job>()
        newCuts.forEach { cut ->
            val i = clips.indexOfFirst { it.id == cut.nextId }
            val prev = clips.getOrNull(i - 1) ?: return@forEach
            val from = prev.endMs - (cut.lenMs * prev.speed).toLong()
            val a = outAspect
            t[cut.nextId] = Job("t|${prev.uri}|$from|${cut.lenMs}|${prev.speed}|$a", prev.uri, from, cut.lenMs, prev.speed, true, a, cut.startMs)
        }
        cuts = newCuts
        tails = t
        val keep = newCuts.map { headKey(it) }.toSet() + t.values.map { it.key }
        ready.keys.retainAll(keep)
        synchronized(lock) { lock.notifyAll() }
    }

    fun close() {
        closed = true
        synchronized(lock) { lock.notifyAll() }
        ready.clear(); lastBmp = null
    }

    private fun pick(p: Pics?, startMs: Long, timelineMs: Long): Pair<String, ByteArray>? {
        val h = p ?: return null
        if (h.frames.isEmpty()) return null
        var idx = ((timelineMs - startMs).coerceAtLeast(0L) / STEP_MS).toInt().coerceIn(0, h.frames.lastIndex)
        while (idx > 0 && h.frames[idx] == null) idx--
        val bytes = h.frames[idx] ?: return null
        return "${h.key}#$idx" to bytes
    }

    /** JPEG of clip 2's picture at [timelineMs] (upright), with a key that changes when the picture changes. */
    fun headBytes(cut: OverlapCut, timelineMs: Long): Pair<String, ByteArray>? = pick(ready[headKey(cut)], cut.startMs, timelineMs)

    /** JPEG of clip 1's picture at [timelineMs], cut to [outAspect] and stored upside down (ready for OpenGL). */
    fun tailBytes(cut: OverlapCut, timelineMs: Long): Pair<String, ByteArray>? {
        val j = tails[cut.nextId] ?: return null
        return pick(ready[j.key], cut.startMs, timelineMs)
    }

    override fun headFrame(cut: OverlapCut, timelineMs: Long): Bitmap? {
        val (k, bytes) = headBytes(cut, timelineMs) ?: return null
        if (k == lastKey) lastBmp?.let { return it }
        val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return lastBmp
        lastKey = k; lastBmp = bmp
        return bmp
    }

    private fun loop() {
        while (!closed) {
            // the transition nearest to the playhead first
            val pos = runCatching { playheadMs() }.getOrDefault(0L)
            val jobs = ArrayList<Job>()
            cuts.forEach { c -> jobs += Job(headKey(c), c.uri, c.nextRawMs, c.lenMs, c.speed, false, 0f, c.startMs) }
            jobs += tails.values
            val todo = jobs.filter { !ready.containsKey(it.key) }
                .minByOrNull { if (pos < it.near) it.near - pos else pos - it.near + 60_000L }
            if (todo == null) {
                synchronized(lock) { runCatching { lock.wait(2000) } }
                continue
            }
            val frames = runCatching { read(todo) }.getOrDefault(emptyList())
            val still = cuts.any { headKey(it) == todo.key } || tails.values.any { it.key == todo.key }
            if (still) ready[todo.key] = Pics(todo.key, frames)
        }
    }

    private fun read(j: Job): List<ByteArray?> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(app, j.uri)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            var dw = if (rot == 90 || rot == 270) h else w
            var dh = if (rot == 90 || rot == 270) w else h
            if (dw <= 0 || dh <= 0) return emptyList()
            val big = maxOf(dw, dh)
            if (big > MAX_SIDE) { val f = MAX_SIDE.toFloat() / big; dw = (dw * f).toInt(); dh = (dh * f).toInt() }
            dw = dw.coerceAtLeast(16); dh = dh.coerceAtLeast(16)
            val out = ArrayList<ByteArray?>()
            var t = 0L
            while (t <= j.lenMs && !closed) {
                val srcUs = (j.fromSrcMs + (t * j.speed).toLong()) * 1000L
                var bmp = runCatching {
                    if (android.os.Build.VERSION.SDK_INT >= 27)
                        r.getScaledFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST, dw, dh)
                    else r.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { b ->
                        if (b.width != dw || b.height != dh) Bitmap.createScaledBitmap(b, dw, dh, true).also { if (it !== b) b.recycle() } else b
                    }
                }.getOrNull()
                if (bmp != null && j.flip) bmp = cropFlip(bmp, j.aspect)
                out += bmp?.let { b ->
                    val bo = ByteArrayOutputStream()
                    b.compress(Bitmap.CompressFormat.JPEG, 85, bo)
                    b.recycle()
                    bo.toByteArray()
                }
                t += STEP_MS
            }
            return out
        } finally {
            runCatching { r.release() }
        }
    }

    /** Cut to [aspect] (centre, like the preview fills its box) and turn upside down (OpenGL rows start at the bottom). */
    private fun cropFlip(b: Bitmap, aspect: Float): Bitmap {
        var cw = b.width; var ch = b.height
        if (aspect > 0f) {
            val a = b.width.toFloat() / b.height
            if (a > aspect) cw = (b.height * aspect).toInt().coerceIn(1, b.width) else ch = (b.width / aspect).toInt().coerceIn(1, b.height)
        }
        val m = Matrix().apply { preScale(1f, -1f) }
        val out = Bitmap.createBitmap(b, (b.width - cw) / 2, (b.height - ch) / 2, cw, ch, m, true)
        if (out !== b) b.recycle()
        return out
    }

    companion object {
        const val STEP_MS = 40L          // 25 pictures a second
        const val MAX_SIDE = 720
    }
}
