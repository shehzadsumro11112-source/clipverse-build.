package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Picture 2 of every transition for the PREVIEW, read AHEAD of time (like CapCut): when a transition is added, the first
 * ~1 second of the next clip is read once in the background (small JPEGs in memory, 25 per second). While the video plays the
 * GPU just takes the right picture, so no extra video decoder has to run in step with the main video.
 * (The old way, a live helper player, often was not ready in time - the transition looked like a plain cut - was switched off
 * next to a video layer, and could crash the app when it was swapped.)
 */
class PreviewHeadFrames(context: Context) : OverlapFrames {
    private val app = context.applicationContext
    private class Head(val key: String, val frames: List<ByteArray?>)
    private val ready = ConcurrentHashMap<String, Head>()
    @Volatile private var cuts: List<OverlapCut> = emptyList()
    @Volatile var playheadMs: () -> Long = { 0L }
    private val lock = Object()
    @Volatile private var closed = false
    @Volatile private var lastKey = ""
    @Volatile private var lastBmp: Bitmap? = null

    private val worker = Thread({ loop() }, "transition-frames").apply { priority = Thread.MIN_PRIORITY + 1; isDaemon = true; start() }

    private fun keyOf(c: OverlapCut) = "${c.uri}|${c.nextRawMs}|${c.lenMs}|${c.speed}"

    /** Call when the clips (and so the transitions) changed. */
    fun update(newCuts: List<OverlapCut>) {
        cuts = newCuts
        val keep = newCuts.map { keyOf(it) }.toSet()
        ready.keys.retainAll(keep)
        synchronized(lock) { lock.notifyAll() }
    }

    fun close() {
        closed = true
        synchronized(lock) { lock.notifyAll() }
        ready.clear(); lastBmp = null
    }

    override fun headFrame(cut: OverlapCut, timelineMs: Long): Bitmap? {
        val h = ready[keyOf(cut)] ?: return null
        if (h.frames.isEmpty()) return null
        var idx = ((timelineMs - cut.startMs).coerceAtLeast(0L) / STEP_MS).toInt().coerceIn(0, h.frames.lastIndex)
        while (idx > 0 && h.frames[idx] == null) idx--
        val bytes = h.frames[idx] ?: h.frames.firstOrNull { it != null } ?: return null
        val k = "${h.key}#$idx"
        if (k == lastKey) lastBmp?.let { return it }
        val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return lastBmp
        lastKey = k; lastBmp = bmp
        return bmp
    }

    private fun loop() {
        while (!closed) {
            // the transition nearest to the playhead first
            val pos = runCatching { playheadMs() }.getOrDefault(0L)
            val todo = cuts.filter { !ready.containsKey(keyOf(it)) }
                .minByOrNull { if (pos < it.startMs) it.startMs - pos else if (pos > it.endMs) pos - it.endMs + 60_000L else 0L }
            if (todo == null) {
                synchronized(lock) { runCatching { lock.wait(2000) } }
                continue
            }
            val key = keyOf(todo)
            val frames = runCatching { read(todo) }.getOrDefault(emptyList())
            if (cuts.any { keyOf(it) == key }) ready[key] = Head(key, frames)
            com.clipverse.app.core.util.CrashReport.crumb("transition frames ready: ${frames.count { it != null }} for clip ${todo.nextId}")
        }
    }

    private fun read(cut: OverlapCut): List<ByteArray?> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(app, cut.uri)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: cut.width
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: cut.height
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            var dw = if (rot == 90 || rot == 270) h else w
            var dh = if (rot == 90 || rot == 270) w else h
            val big = maxOf(dw, dh).coerceAtLeast(1)
            if (big > MAX_SIDE) { val f = MAX_SIDE.toFloat() / big; dw = (dw * f).toInt(); dh = (dh * f).toInt() }
            val out = ArrayList<ByteArray?>()
            var t = 0L
            while (t <= cut.lenMs && !closed) {
                val srcUs = (cut.nextRawMs + (t * cut.speed).toLong()) * 1000L
                val bmp = runCatching {
                    if (android.os.Build.VERSION.SDK_INT >= 27)
                        r.getScaledFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST, dw.coerceAtLeast(16), dh.coerceAtLeast(16))
                    else r.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { b ->
                        if (maxOf(b.width, b.height) > MAX_SIDE) Bitmap.createScaledBitmap(b, dw.coerceAtLeast(16), dh.coerceAtLeast(16), true).also { if (it !== b) b.recycle() } else b
                    }
                }.getOrNull()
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

    companion object {
        const val STEP_MS = 40L          // 25 pictures a second
        const val MAX_SIDE = 720
    }
}
