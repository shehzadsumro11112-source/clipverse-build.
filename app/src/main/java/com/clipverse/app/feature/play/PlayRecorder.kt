package com.clipverse.app.feature.play

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Brings picture and sound together in one MP4. What comes before both are known waits. */
internal class PlayMux(private val out: File, private val tracks: Int) {
    private val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private class Piece(val track: Int, val data: ByteArray, val time: Long, val flags: Int)
    private val waiting = ArrayList<Piece>(); private val ids = IntArray(2) { -1 }; private var added = 0; private var started = false
    private val info = MediaCodec.BufferInfo(); private val last = LongArray(2) { -1L }
    var pictures = 0; private set

    @Synchronized fun format(kind: Int, f: MediaFormat) {
        if (ids[kind] >= 0) return
        ids[kind] = mux.addTrack(f); if (++added < tracks) return
        mux.start(); started = true; waiting.forEach { write(it.track, ByteBuffer.wrap(it.data), it.data.size, it.time, it.flags) }; waiting.clear()
    }
    @Synchronized fun sample(kind: Int, b: ByteBuffer, size: Int, time: Long, flags: Int) {
        if (!started) { val d = ByteArray(size); b.get(d); waiting += Piece(kind, d, time, flags); return }
        write(kind, b, size, time, flags)
    }
    private fun write(kind: Int, b: ByteBuffer, size: Int, time: Long, flags: Int) {
        // times must grow
        val t = maxOf(time, last[kind] + 1); last[kind] = t; info.set(b.position(), size, t, flags); mux.writeSampleData(ids[kind], b, info); if (kind == 0) pictures++
    }
    @Synchronized fun end(): Boolean { val ok = started; runCatching { if (started) mux.stop() }.onFailure { started = false }; runCatching { mux.release() }; return ok && started && pictures > 0 }
}

/** An AAC encoder that takes sound in pieces. */
internal class PlayAac(private val mux: PlayMux, private val rate: Int, private val channels: Int, bits: Int = 128_000) {
    private val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, bits); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 14)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start()
    }
    private val info = MediaCodec.BufferInfo(); private var frames = 0L
    /** [n] numbers of [s] from [from] on */
    fun write(s: ShortArray, from: Int, n: Int) {
        var at = from; val end = from + n
        while (at < end) {
            val i = enc.dequeueInputBuffer(20_000); if (i < 0) { drain(false); continue }
            val b = enc.getInputBuffer(i)!!; b.clear(); b.order(ByteOrder.nativeOrder()); val m = minOf(end - at, b.remaining() / 2, 4096 * channels)
            b.asShortBuffer().put(s, at, m); enc.queueInputBuffer(i, 0, m * 2, frames * 1_000_000L / rate, 0); frames += m / channels; at += m; drain(false)
        }
    }
    fun end() {
        var tries = 0
        while (tries++ < 200) { val i = enc.dequeueInputBuffer(20_000); if (i >= 0) { enc.queueInputBuffer(i, 0, 0, frames * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }; drain(false) }
        drain(true); release()
    }
    fun release() { runCatching { enc.stop() }; runCatching { enc.release() } }
    private fun drain(end: Boolean) {
        var idle = 0
        while (true) {
            val i = enc.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++idle > 200) return; continue }
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { mux.format(1, enc.outputFormat); continue }
            if (i < 0) continue
            val b = enc.getOutputBuffer(i)
            if (b != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { b.position(info.offset); b.limit(info.offset + info.size); mux.sample(1, b, info.size, info.presentationTimeUs, MediaCodec.BUFFER_FLAG_KEY_FRAME) }
            enc.releaseOutputBuffer(i, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }
}

/**
 * Records what the engine draws, with the microphone. Our own recorder, because a clip must begin and end with exactly the right picture
 * (the thing fills the screen) and the sounds of throwing and catching are mixed in while it records.
 */
class PlayRecorder(val file: File, val w: Int, val h: Int, private val microphone: Boolean, bits: Int = w * h * 5, private val onEnd: (ok: Boolean, ms: Long) -> Unit) {
    private val mux = PlayMux(file, 2)
    private val video: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val surface: Surface
    @Volatile private var first = 0L; @Volatile private var last = 0L          // times of the pictures (System.nanoTime)
    @Volatile private var ending = false; @Volatile private var dropped = false
    private class Sound(val pcm: ShortArray, val at: Long, val gain: Float)
    private val sounds = ArrayList<Sound>()

    init {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, bits)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1); if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }
        try { video.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); surface = video.createInputSurface(); video.start() } catch (t: Throwable) { runCatching { video.release() }; throw t }
    }
    private val pictures = Thread({ drain() }, "play-rec-video").apply { start() }
    private val sound = Thread({ runCatching { listen() }.onFailure { android.util.Log.w("PlayRecorder", "sound", it); problem = it } }, "play-rec-audio").apply { priority = Thread.MAX_PRIORITY; start() }
    @Volatile private var problem: Throwable? = null

    /** the next picture was drawn at [nano]; returns its time inside the file */
    fun picture(nano: Long): Long { if (first == 0L) first = nano; last = maxOf(last, nano); return nano - first }
    /** plays [pcm] (44.1 kHz, mono) into the recording at the moment [nano] */
    fun sound(pcm: ShortArray, nano: Long, gain: Float = 1f) { synchronized(sounds) { sounds += Sound(pcm, nano, gain) } }

    /** the next picture can be jumped to in the file */
    fun sync() { runCatching { video.setParameters(android.os.Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } }

    fun finish() {
        if (ending) return
        ending = true
        Thread({
            if (first == 0L) dropped = true
            runCatching { video.signalEndOfInputStream() }
            pictures.join(8000); sound.join(8000)
            runCatching { video.stop() }; runCatching { video.release() }; runCatching { surface.release() }
            val ok = !dropped && mux.end() && problem == null && file.length() > 0
            if (dropped) { runCatching { mux.end() }; file.delete() }
            onEnd(ok, (last - first) / 1_000_000L)
        }, "play-rec-end").start()
    }
    fun cancel() { dropped = true; finish() }

    private fun drain() {
        val info = MediaCodec.BufferInfo(); var idle = 0
        try {
            while (true) {
                val i = video.dequeueOutputBuffer(info, 10_000L)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (ending && (dropped || ++idle > 300)) return; continue }
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { mux.format(0, video.outputFormat); continue }
                if (i < 0) continue
                idle = 0; val b = video.getOutputBuffer(i)
                if (b != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { b.position(info.offset); b.limit(info.offset + info.size); mux.sample(0, b, info.size, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) }
                video.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        } catch (e: IllegalStateException) { problem = e }
    }

    // ---- sound: it is kept back for half a second, so a sound can still be mixed in for something that was seen just now
    private class Part(val pcm: ShortArray, val at: Long)

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord? {
        if (!microphone) return null
        for (source in intArrayOf(MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.MIC)) {
            val r = runCatching { AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, RATE / 2)) }.getOrNull() ?: continue
            if (r.state == AudioRecord.STATE_INITIALIZED && runCatching { r.startRecording(); r.recordingState == AudioRecord.RECORDSTATE_RECORDING }.getOrDefault(false)) return r
            r.release()
        }
        return null
    }

    private fun listen() {
        val mic = open(); val aac = PlayAac(mux, RATE, 1)
        try {
            val parts = ArrayDeque<Part>(); val buf = ShortArray(1024); var read = 0L; val ts = AudioTimestamp(); var base = Long.MIN_VALUE; var given = 0L; val one = ShortArray(1024)
            /** gives everything up to the moment [until] to the encoder */
            fun give(until: Long) {
                if (first == 0L) { while (parts.size > 60) parts.removeFirst(); return }
                while (true) {
                    val at = first + given * 1_000_000_000L / RATE; val end = at + one.size * 1_000_000_000L / RATE; if (end > until) return
                    // the pieces of the microphone that lie in this stretch
                    for (i in one.indices) one[i] = 0
                    while (parts.isNotEmpty() && parts.first().let { it.at + it.pcm.size * 1_000_000_000L / RATE <= at }) parts.removeFirst()
                    for (p in parts) { val o = ((p.at - at) * RATE / 1_000_000_000L).toInt(); if (o >= one.size) break; for (i in maxOf(0, o) until minOf(one.size, o + p.pcm.size)) one[i] = p.pcm[i - o] }
                    synchronized(sounds) { for (s in sounds) { val o = ((s.at - at) * RATE / 1_000_000_000L).toInt(); if (o >= one.size || o + s.pcm.size <= 0) continue; for (i in maxOf(0, o) until minOf(one.size, o + s.pcm.size)) one[i] = mix(one[i].toInt(), s.pcm[i - o] * s.gain) } }
                    aac.write(one, 0, one.size); given += one.size
                }
            }
            while (!ending) {
                if (mic == null) { Thread.sleep(20); give(System.nanoTime() - HOLD); continue }
                val n = mic.read(buf, 0, buf.size); if (n <= 0) { Thread.sleep(5); continue }
                val now = System.nanoTime() - n * 1_000_000_000L / RATE
                val exact = if (mic.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS && ts.nanoTime > 0) ts.nanoTime + (read - ts.framePosition) * 1_000_000_000L / RATE else now
                // one steady clock for the whole recording; only a large jump sets it again
                val own = if (base == Long.MIN_VALUE) exact else base + read * 1_000_000_000L / RATE
                if (base == Long.MIN_VALUE || kotlin.math.abs(own - exact) > 60_000_000L) base = exact - read * 1_000_000_000L / RATE
                parts.addLast(Part(buf.copyOf(n), base + read * 1_000_000_000L / RATE)); read += n
                give(System.nanoTime() - HOLD)
            }
            if (dropped || first == 0L) { aac.release(); return }
            // what is still on its way until the last picture
            val until = last + 33_000_000L; var more = 0
            while (mic != null && more++ < 60 && (parts.lastOrNull()?.let { it.at + it.pcm.size * 1_000_000_000L / RATE } ?: 0L) < until) { val n = mic.read(buf, 0, buf.size); if (n <= 0) break; parts.addLast(Part(buf.copyOf(n), base + read * 1_000_000_000L / RATE)); read += n }
            give(until + 1024 * 1_000_000_000L / RATE); aac.end()
        } finally { runCatching { mic?.stop() }; runCatching { mic?.release() } }
    }

    companion object {
        const val RATE = 44100
        private const val HOLD = 500_000_000L
        /** adds two sounds without cracking */
        fun mix(a: Int, b: Float): Short { val s = a + b; val x = kotlin.math.abs(s); return (if (x < 26000f) s else kotlin.math.sign(s) * (26000f + 6700f * (1f - kotlin.math.exp(-(x - 26000f) / 6700f)))).toInt().coerceIn(-32768, 32767).toShort() }
    }
}
