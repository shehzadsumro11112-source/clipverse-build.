package com.clipverse.app.feature.proeditor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * Waveform of a generated voice (wav file written by the phone's text-to-speech engine).
 * Reads the 16-bit samples itself, so it needs no decoder. Returns [bars] values 0..1 for the part of the file that plays
 * (from [AudioItem.inMs] for [AudioItem.durationMs]), or null when the file is not a plain 16-bit wav.
 */
object AudioWaveform {
    private val cache = ConcurrentHashMap<String, FloatArray>()

    fun peaks(item: AudioItem, bars: Int): FloatArray? {
        val key = "${item.uri}|${item.inMs}|${item.durationMs}|$bars"
        cache[key]?.let { return it }
        val path = item.uri.path ?: return null
        val p = readWav(File(path), item.inMs, item.durationMs, bars) ?: return null
        cache[key] = p
        return p
    }

    private fun readWav(file: File, fromMs: Long, lenMs: Long, bars: Int): FloatArray? {
        if (!file.exists() || file.length() < 64L || bars <= 0) return null
        return try {
            RandomAccessFile(file, "r").use<RandomAccessFile, FloatArray?> { f ->
                val head = ByteArray(12)
                f.readFully(head)
                if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") return null
                var channels = 0
                var rate = 0
                var bits = 0
                var dataPos = -1L
                var dataLen = 0L
                val ch = ByteArray(8)
                while (f.filePointer + 8 <= f.length()) {
                    f.readFully(ch)
                    val id = String(ch, 0, 4, Charsets.US_ASCII)
                    val size = ByteBuffer.wrap(ch, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    if (id == "fmt ") {
                        val fmt = ByteArray(minOf(size, 16L).toInt())
                        f.readFully(fmt)
                        if (fmt.size >= 16) {
                            val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                            channels = bb.getShort(2).toInt()
                            rate = bb.getInt(4)
                            bits = bb.getShort(14).toInt()
                        }
                        f.seek(f.filePointer + (size - fmt.size) + (size and 1L))
                    } else if (id == "data") {
                        dataPos = f.filePointer
                        dataLen = minOf(size, f.length() - dataPos)
                        break
                    } else {
                        f.seek(f.filePointer + size + (size and 1L))
                    }
                }
                if (dataPos < 0 || channels < 1 || rate < 4000 || bits != 16) return null

                val frameBytes = channels * 2
                val totalFrames = dataLen / frameBytes
                val startFrame = (fromMs * rate / 1000L).coerceIn(0L, totalFrames)
                val wantFrames = (lenMs * rate / 1000L).coerceAtLeast(bars.toLong())
                val endFrame = minOf(totalFrames, startFrame + wantFrames)
                val frames = (endFrame - startFrame).toInt()
                if (frames < bars) return null

                val buf = ByteArray(frames * frameBytes)
                f.seek(dataPos + startFrame * frameBytes)
                f.readFully(buf)
                val sb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()

                val out = FloatArray(bars)
                for (b in 0 until bars) {
                    val from = (b.toLong() * frames / bars).toInt()
                    val to = ((b + 1L) * frames / bars).toInt().coerceAtLeast(from + 1)
                    var peak = 0
                    var i = from
                    // look at about 200 samples per bar: enough for the shape, quick for long voices
                    val step = ((to - from) / 200).coerceAtLeast(1)
                    while (i < to) {
                        val v = Math.abs(sb.get(i * channels).toInt())
                        if (v > peak) peak = v
                        i += step
                    }
                    out[b] = peak / 32768f
                }
                val max = out.max().coerceAtLeast(0.02f)
                for (i in out.indices) out[i] = Math.pow((out[i] / max).toDouble(), 0.7).toFloat().coerceIn(0.08f, 1f)
                out
            }
        } catch (_: Exception) {
            null
        }
    }
}

/** The waveform of [item] (null while it is still being read, or when the item has none). Read off the main thread, cached. */
@Composable
fun rememberWaveform(item: AudioItem): FloatArray? {
    val peaks by produceState<FloatArray?>(null, item.uri, item.inMs, item.durationMs, item.waveform) {
        value = if (item.waveform) withContext(Dispatchers.IO) { AudioWaveform.peaks(item, 200) } else null
    }
    return peaks
}
