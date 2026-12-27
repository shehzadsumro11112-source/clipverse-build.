@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.sounds

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.clipverse.app.core.util.UploadException
import com.clipverse.app.data.model.SoundRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

/** Sounds as files on the phone: got once from the internet, without the picture of a video, and cut to the chosen part. */
object SoundFiles {
    private const val ROOM = 120L * 1024 * 1024
    private const val AAC = "audio/mp4a-latm"
    private fun dir(ctx: Context) = File(ctx.cacheDir, "sounds").apply { mkdirs() }
    private fun key(url: String) = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).take(10).joinToString("") { "%02x".format(it) }

    /** the whole sound; the second time it is there at once (the wave and "Use" may ask for the same one at the same moment) */
    suspend fun get(ctx: Context, s: SoundRef): File = turns.getOrPut(s.url) { Mutex() }.withLock { fetch(ctx, s) }
    private val turns = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private suspend fun fetch(ctx: Context, s: SoundRef): File {
        if (s.url.startsWith("file:")) return File(checkNotNull(Uri.parse(s.url).path)).also { if (!it.isFile) throw UploadException("This song is not on the phone any more.") }
        val d = dir(ctx); val k = key(s.url)
        d.listFiles()?.firstOrNull { it.name.startsWith("$k.") && it.extension != "tmp" }?.let { it.setLastModified(System.currentTimeMillis()); return it }
        val raw = File(d, "$k.tmp"); SoundHub.download(s.url, raw)
        return withContext(Dispatchers.IO) {
            try {
                val (mime, video) = look(raw) ?: throw UploadException("This video has no sound.")
                val out = File(d, "$k." + when (mime) { AAC -> "m4a"; "audio/mpeg" -> "mp3"; else -> "audio" })
                if (video && mime == AAC) { val cut = File(d, "$k.cut.tmp"); copy(raw, cut, 0L, Long.MAX_VALUE); raw.delete(); cut.renameTo(out) } else raw.renameTo(out)
                tidy(d, out); out
            } finally { raw.delete() }
        }
    }

    /** a song from the phone is copied first, so it is still there when the video is posted later */
    suspend fun fromPhone(ctx: Context, uri: Uri): SoundRef = withContext(Dispatchers.IO) {
        var name = "Song from the phone"
        runCatching { ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) name = c.getString(0) ?: name } }
        val f = File(dir(ctx), "phone_${System.currentTimeMillis()}.audio")
        (ctx.contentResolver.openInputStream(uri) ?: throw UploadException("This song could not be opened.")).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        if (look(f) == null) { f.delete(); throw UploadException("This file has no sound. Choose another song.") }
        SoundRef("", Uri.fromFile(f).toString(), "", 0L, name.substringBeforeLast('.').take(60))
    }

    /** [f] from [startMs] on, at most [mostMs] long, as its own file */
    suspend fun part(ctx: Context, f: File, startMs: Long, mostMs: Long, out: File): File {
        val mime = withContext(Dispatchers.IO) { look(f)?.first }
        if (mime == AAC) withContext(Dispatchers.IO) { copy(f, out, startMs * 1000, (startMs + mostMs) * 1000) } else convert(ctx, f, startMs, mostMs, out)
        if (out.length() < 200) throw UploadException("The sound could not be added.")
        return out
    }

    fun lengthMs(f: File): Long = runCatching { val ex = MediaExtractor(); try { ex.setDataSource(f.path); audio(ex)?.second?.getLong(MediaFormat.KEY_DURATION)?.div(1000) ?: 0L } finally { ex.release() } }.getOrDefault(0L)

    private fun audio(ex: MediaExtractor): Pair<Int, MediaFormat>? = (0 until ex.trackCount).firstNotNullOfOrNull { i -> ex.getTrackFormat(i).takeIf { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }?.let { i to it } }

    /** (kind of sound, is there a picture too); null = no sound */
    private fun look(f: File): Pair<String, Boolean>? = runCatching {
        val ex = MediaExtractor()
        try { ex.setDataSource(f.path); val a = audio(ex) ?: return null; a.second.getString(MediaFormat.KEY_MIME).orEmpty() to (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") } } finally { ex.release() }
    }.getOrNull()

    /** the sound as it is, nothing is worked out again: quick, and as good as before */
    private fun copy(from: File, to: File, startUs: Long, endUs: Long) {
        val ex = MediaExtractor(); var mux: MediaMuxer? = null
        try {
            ex.setDataSource(from.path); val (i, fmt) = audio(ex) ?: throw UploadException("This video has no sound."); ex.selectTrack(i)
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val m = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); mux = m; val t = m.addTrack(fmt); m.start()
            val b = ByteBuffer.allocate(512 * 1024); val info = MediaCodec.BufferInfo(); var first = -1L; var last = -1L
            while (true) {
                val n = ex.readSampleData(b, 0); val at = ex.sampleTime; if (n < 0 || at >= endUs) break
                if (first < 0) first = at
                val now = maxOf(at - first, last + 1); last = now; info.set(0, n, now, MediaCodec.BUFFER_FLAG_KEY_FRAME); m.writeSampleData(t, b, info); ex.advance()
            }
            if (last < 0) throw UploadException("The sound could not be added."); m.stop()
        } finally { ex.release(); runCatching { mux?.release() } }
    }

    private suspend fun convert(ctx: Context, f: File, startMs: Long, mostMs: Long, out: File) = withContext(Dispatchers.Main) {
        val len = withContext(Dispatchers.IO) { lengthMs(f) }
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).apply { if (len <= 0 || startMs + mostMs < len) setEndPositionMs(startMs + mostMs) }.build()
        suspendCancellableCoroutine<Unit> { c ->
            val t = Transformer.Builder(ctx).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (c.isActive) c.resume(Unit) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { if (c.isActive) c.resumeWithException(UploadException("This song could not be added (${exportException.errorCodeName}). Try another one.")) }
            }).build()
            c.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { t.cancel() } }
            t.start(EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(f)).setClippingConfiguration(clip).build()).setRemoveVideo(true).build(), out.path)
        }
    }

    /**
     * How loud the sound is along its way, 0..1 for every bar: only a short look at each place, so a long song is quick too.
     * What comes out is counted, not timed: after a jump some decoders go on with their own clock.
     */
    fun peaks(f: File, bars: Int = 72): FloatArray? = runCatching {
        val ex = MediaExtractor(); var codec: MediaCodec? = null
        try {
            ex.setDataSource(f.path); val (i, fmt) = audio(ex) ?: return null; ex.selectTrack(i); val dur = fmt.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1)
            val c = MediaCodec.createDecoderByType(checkNotNull(fmt.getString(MediaFormat.KEY_MIME))); codec = c; c.configure(fmt, null, null, 0); c.start()
            val power = ArrayList<Double>(); var sum = 0.0; var n = 0; val info = MediaCodec.BufferInfo(); var bar = 0; var got = 0; var fed = false; var whole = false; val end = SystemClock.elapsedRealtime() + 9000
            while (SystemClock.elapsedRealtime() < end) {
                var gave = false                                              // as long as the decoder takes more, nobody waits for what comes out
                if (!fed) { val q = c.dequeueInputBuffer(0); if (q >= 0) { gave = true
                    val size = if (bar >= bars) -1 else ex.readSampleData(checkNotNull(c.getInputBuffer(q)), 0)
                    if (size < 0) { c.queueInputBuffer(q, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else { c.queueInputBuffer(q, 0, size, ex.sampleTime.coerceAtLeast(0), 0); if (++got >= 4) { got = 0; bar++; ex.seekTo(dur * bar / bars, MediaExtractor.SEEK_TO_CLOSEST_SYNC) } else ex.advance() }
                } }
                val o = c.dequeueOutputBuffer(info, if (gave) 0 else 4000); if (o < 0) continue
                if (info.size > 0) { val s = checkNotNull(c.getOutputBuffer(o)).apply { position(info.offset); limit(info.offset + info.size) }.order(ByteOrder.nativeOrder()).asShortBuffer(); while (s.hasRemaining()) { val v = s.get().toDouble(); sum += v * v; if (++n == 256) { power += sum; sum = 0.0; n = 0 } } }
                c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { whole = true; break }
            }
            if (!whole || power.size < bars) return null                       // better no wave than a wrong one
            val r = FloatArray(bars) { k -> val a = k * power.size / bars; val b = ((k + 1) * power.size / bars).coerceAtLeast(a + 1); var s = 0.0; for (j in a until b) s += power[j]; sqrt(s / (b - a)).toFloat() }
            val top = r.max(); if (top <= 0f) null else FloatArray(bars) { (r[it] / top).coerceIn(0f, 1f) }
        } finally { ex.release(); runCatching { codec?.stop() }; runCatching { codec?.release() } }
    }.getOrNull()

    /** the oldest ones go when they take too much room */
    private fun tidy(d: File, keep: File) {
        val now = System.currentTimeMillis(); d.listFiles()?.filter { it.extension == "tmp" && now - it.lastModified() > 3600_000 }?.forEach { it.delete() }
        val l = d.listFiles()?.filter { it != keep && it.extension != "tmp" }?.sortedByDescending { it.lastModified() } ?: return; var sum = keep.length()
        for (f in l) { sum += f.length(); if (sum > ROOM) f.delete() }
    }
}
