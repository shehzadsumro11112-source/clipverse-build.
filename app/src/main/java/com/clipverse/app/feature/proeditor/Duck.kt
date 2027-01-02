@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * "Lower the music while somebody speaks": the music goes down a little before the first word and comes back after the last one.
 * Somebody speaks where a voice-over or a made voice is loud, and where there is a caption. With none of them the own sound of the clips is listened to.
 * The preview and the export use the same times and the same curve.
 */
internal class Duck(val times: List<LongRange>, val amount: Float) {
    /** 1 = as loud as it is set, 1 - amount = while somebody speaks. [ms] = time of the project. */
    fun gainAt(ms: Long): Float {
        if (times.isEmpty() || amount <= 0f) return 1f
        // the last one that begins before (ms + DOWN), and its neighbour
        var lo = 0; var hi = times.size
        while (lo < hi) { val m = (lo + hi) / 2; if (times[m].first <= ms + DOWN) lo = m + 1 else hi = m }
        var deep = 0f
        for (i in max(0, lo - 2) until lo) {
            val r = times[i]
            val d = when { ms < r.first -> 1f - (r.first - ms) / DOWN.toFloat(); ms <= r.last -> 1f; else -> 1f - (ms - r.last) / UP.toFloat() }
            deep = max(deep, d.coerceIn(0f, 1f))
        }
        return 1f - amount * deep * deep * (3f - 2f * deep)
    }

    companion object {
        const val DOWN = 250L; const val UP = 700L
        val steps = listOf("Off" to 0f, "A little" to 0.4f, "Medium" to 0.65f, "Strong" to 0.85f)

        /** pieces that are close to each other become one; a click is not a word */
        fun join(l: List<LongRange>, gap: Long = 800L, least: Long = 120L): List<LongRange> {
            val out = ArrayList<LongRange>()
            for (r in l.sortedBy { it.first }) {
                val p = out.lastOrNull()
                if (p != null && r.first - p.last <= gap) { if (r.last > p.last) out[out.lastIndex] = p.first..r.last } else out += r
            }
            return out.filter { it.last - it.first >= least }
        }

        /** Where a sound is loud. [loud] = [SoundPicture] values of the file, the used part begins at [inMs] of it and at [at] of the project. */
        fun loudTimes(loud: FloatArray, inMs: Long, lenMs: Long, at: Long, speed: Float = 1f, least: Float = 0.22f): List<LongRange> {
            val out = ArrayList<LongRange>(); val k = SoundPicture.PerSecond / 1000.0
            val a = (inMs * k).toInt().coerceAtLeast(0); val b = min(loud.size, ((inMs + lenMs * speed) * k).toInt())
            var from = -1
            for (i in a..b) {
                val on = i < b && loud[i] >= least
                if (on && from < 0) from = i
                if (!on && from >= 0) {
                    fun t(n: Int): Long = at + (((n / k) - inMs) / speed).toLong()
                    out += t(from)..t(i); from = -1
                }
            }
            return out
        }

        /** Listens to the project. Takes a while for long files; they are read once. Null = nothing to do. */
        suspend fun of(ctx: Context, s: EditorState): Duck? {
            if (s.duck <= 0f || (s.audio == null && s.extraAudios.isEmpty())) return null
            val l = ArrayList<LongRange>()
            val voices = listOfNotNull(s.voice) + listOfNotNull(s.audio).filter { it.waveform } + s.extraAudios.filter { it.waveform }
            for (v in voices) {
                val len = v.barLengthMs(s.totalMs); val loud = SoundPicture.read(ctx, v.uri)
                l += if (loud == null) listOf(v.startMs..v.startMs + len) else loudTimes(loud, v.inMs, len, v.startMs)
            }
            s.texts.forEach { if (it.kind == TextKind.CAPTION) l += it.startMs..it.endMs }
            if (l.isEmpty()) {
                var at = 0L
                for (c in s.clips) {
                    if (c.volume > 0f) SoundPicture.read(ctx, c.uri)?.let { l += loudTimes(it, c.startMs, c.timelineMs, at, c.speed, 0.34f) }
                    at += c.timelineMs
                }
            }
            return Duck(join(l), s.duck.coerceIn(0f, 0.95f))
        }

        /** everything that decides when somebody speaks: as long as it is the same, nobody has to listen again */
        fun key(s: EditorState): Any = listOf(s.duck, s.voice, s.audio?.takeIf { it.waveform }, s.extraAudios.filter { it.waveform }, s.audio == null && s.extraAudios.isEmpty(),
            s.texts.filter { it.kind == TextKind.CAPTION }.map { it.startMs to it.endMs }, s.clips.map { listOf(it.uri, it.startMs, it.endMs, it.speed, it.volume > 0f) })
    }
}

/** The same in the export: [startMs] = where this sound begins in the project. */
internal class DuckProcessor(private val duck: Duck, private val startMs: Long) : BaseAudioProcessor() {
    private var frame = 0L
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        frame = 0L; return inputAudioFormat
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining(); if (size == 0) return
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1); val rate = inputAudioFormat.sampleRate.toLong()
        val out = replaceOutputBuffer(size); val frames = size / (2 * ch)
        val block = (rate / 200).toInt().coerceAtLeast(1)                // a new value every 5 ms, a straight line in between
        fun at(f: Long) = duck.gainAt(startMs + f * 1000L / rate)
        var done = 0
        while (done < frames) {
            val inBlock = (frame % block).toInt(); val n = min(block - inBlock, frames - done)
            val first = frame - inBlock; val g0 = at(first); val g1 = at(first + block)
            for (i in 0 until n) {
                val g = g0 + (g1 - g0) * (inBlock + i) / block
                for (c in 0 until ch) out.putShort((inputBuffer.getShort() * g).toInt().coerceIn(-32768, 32767).toShort())
            }
            done += n; frame += n
        }
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }
    override fun onReset() { frame = 0L }
}
