@file:Suppress("DEPRECATION")

package com.clipverse.app.studio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap

/** Decoded audio kept in a file (44.1 kHz stereo) and mapped into memory. */
class FileSound(file: File) : PcmSource {
    private val data: ShortBuffer
    override val frames: Int

    init {
        val raf = RandomAccessFile(file, "r")
        val map = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
        raf.close()
        map.order(ByteOrder.LITTLE_ENDIAN)
        data = map.asShortBuffer()
        frames = data.limit() / 2
    }

    override fun sample(frame: Int, channel: Int) = data.get(frame * 2 + channel).toFloat()
}

/** Sounds are remembered by where they come from, so different projects never mix them up. */
object AudioCache {
    private val sources = ConcurrentHashMap<String, PcmSource>()
    private val peaks = ConcurrentHashMap<String, FloatArray>()
    private val failed = ConcurrentHashMap<String, Boolean>()

    private fun key(asset: Asset) = asset.uri ?: "demo:${asset.scene}:${asset.duration}"

    fun get(asset: Asset?): PcmSource? = if (asset == null) null else sources[key(asset)]

    fun peaks(asset: Asset): FloatArray? = peaks[key(asset)]

    /** Sound lookup for the mixer. */
    fun lookup(scene: Scene): (Int) -> PcmSource? = nestedSources(scene) { get(it) }

    /** Decodes the sound of every media item the scene uses (nested sequences included). */
    fun prepareScene(context: Context, scene: Scene) {
        for (a in usedAssets(scene).values) prepare(context, a)
    }

    /** Slow for long files: call from a background thread. */
    @Synchronized
    fun prepare(context: Context, asset: Asset) {
        val key = key(asset)
        // a nested sequence has no file: its sound is mixed from its own timeline
        if (asset.isNested() || !asset.hasAudio || sources.containsKey(key) || failed.containsKey(key)) return
        try {
            val uri = asset.uri
            val source: PcmSource? = if (uri == null) DemoSound(asset.scene, asset.duration)
            else if (uri.startsWith("pcm:")) FileSound(File(uri.substring(4)))
            else {
                val file = File(studioCache(context), "pcm_" + System.nanoTime() + ".raw")
                decode(context, Uri.parse(uri), file)
                if (file.length() > 8) FileSound(file) else null
            }
            if (source == null) failed[key] = true
            else {
                peaks[key] = peaksOf(source)
                sources[key] = source
            }
        } catch (e: Exception) {
            failed[key] = true
        }
    }

    /** Old decoded files from earlier runs are no longer needed. */
    fun cleanUp(context: Context) {
        if (sources.isNotEmpty()) return
        studioCache(context).listFiles()?.filter { it.name.startsWith("pcm_") }?.forEach { it.delete() }
    }

    private fun decode(context: Context, uri: Uri, file: File) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val out = BufferedOutputStream(FileOutputStream(file), 65536)
        try {
            extractor.setDataSource(context, uri, null)
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                    extractor.selectTrack(i)
                    format = f
                    break
                }
            }
            val input = format ?: return
            val mime = input.getString(MediaFormat.KEY_MIME) ?: return
            var rate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val resampler = Resampler(out)
            if (mime == "audio/raw") {
                // uncompressed WAV: no decoder needed
                val isFloat = input.containsKey("pcm-encoding") && input.getInteger("pcm-encoding") == 4
                val buffer = ByteBuffer.allocateDirect(1 shl 20).order(ByteOrder.nativeOrder())
                while (true) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    buffer.position(0)
                    buffer.limit(size)
                    push(resampler, buffer, isFloat, channels, rate)
                    extractor.advance()
                }
                return
            }
            var isFloat = false
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(input, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            while (idle < 300) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(0)
                    if (index >= 0) {
                        val buffer = decoder.getInputBuffer(index) ?: break
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, 10000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = decoder.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = f.containsKey("pcm-encoding") && f.getInteger("pcm-encoding") == 4
                } else if (index >= 0) {
                    idle = 0
                    val buffer = decoder.getOutputBuffer(index)
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.nativeOrder())
                        push(resampler, buffer, isFloat, channels, rate)
                    }
                    decoder.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else {
                    idle++
                }
            }
        } finally {
            out.close()
            try {
                codec?.release()
            } catch (e: Exception) {
                // nothing to free
            }
            extractor.release()
        }
    }

    private fun push(resampler: Resampler, buffer: ByteBuffer, isFloat: Boolean, channels: Int, rate: Int) {
        if (isFloat) {
            val values = buffer.asFloatBuffer()
            val array = FloatArray(values.remaining())
            values.get(array)
            resampler.write(array, channels, rate)
        } else {
            val values = buffer.asShortBuffer()
            val array = FloatArray(values.remaining())
            for (i in array.indices) array[i] = values.get() / 32768f
            resampler.write(array, channels, rate)
        }
    }

    /** Linear resampling to 44.1 kHz stereo, block by block. */
    private class Resampler(private val out: BufferedOutputStream) {
        private var position = 0.0
        private var lastL = 0f
        private var lastR = 0f

        fun write(data: FloatArray, channels: Int, rate: Int) {
            val count = data.size / channels
            if (count == 0) return
            val step = rate.toDouble() / SAMPLE_RATE
            // position is measured from the last frame of the previous block (index 0)
            while (position < count) {
                val i = position.toInt()
                val part = (position - i).toFloat()
                val l0 = if (i == 0) lastL else data[(i - 1) * channels]
                val r0 = if (i == 0) lastR else data[(i - 1) * channels + Math.min(1, channels - 1)]
                val l1 = data[i * channels]
                val r1 = data[i * channels + Math.min(1, channels - 1)]
                put(l0 + (l1 - l0) * part)
                put(r0 + (r1 - r0) * part)
                position += step
            }
            position -= count
            lastL = data[(count - 1) * channels]
            lastR = data[(count - 1) * channels + Math.min(1, channels - 1)]
        }

        private fun put(value: Float) {
            val v = (Math.max(-1f, Math.min(1f, value)) * 32767).toInt()
            out.write(v and 255)
            out.write((v shr 8) and 255)
        }
    }
}

/** Records the microphone straight into the app's 44.1 kHz stereo format. */
class VoiceRecorder(val file: File) {
    @Volatile private var running = false
    private var thread: Thread? = null

    @Volatile var frames = 0L
        private set

    fun start(): Boolean {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val input = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, 16384))
        } catch (e: Exception) {
            return false
        }
        if (input.state != AudioRecord.STATE_INITIALIZED) {
            input.release()
            return false
        }
        try {
            input.startRecording()
        } catch (e: Exception) {
            input.release()
            return false
        }
        running = true
        thread = Thread(Runnable {
            val data = ShortArray(2048)
            val out = BufferedOutputStream(FileOutputStream(file), 65536)
            try {
                while (running) {
                    val n = input.read(data, 0, data.size)
                    if (n <= 0) break
                    for (i in 0 until n) {
                        val v = data[i].toInt()
                        for (ch in 0..1) {
                            out.write(v and 255)
                            out.write((v shr 8) and 255)
                        }
                    }
                    frames += n
                }
            } finally {
                out.close()
                input.stop()
                input.release()
            }
        })
        thread?.start()
        return true
    }

    /** Returns the recorded length in seconds. */
    fun stop(): Float {
        running = false
        thread?.join(2000)
        thread = null
        return frames.toFloat() / SAMPLE_RATE
    }
}

/** Plays the mixed timeline and acts as the clock for the picture. */
class AudioPlayer {
    @Volatile private var scene: Scene? = null
    @Volatile private var running = false
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    private var from = 0f
    private var startedAt = 0L

    /** Loudest sample of the block being played, 0..1, for the level meter. */
    @Volatile var levelLeft = 0f
        private set
    @Volatile var levelRight = 0f
        private set

    fun start(newScene: Scene, seconds: Float) {
        stop()
        scene = newScene
        from = seconds
        startedAt = android.os.SystemClock.uptimeMillis()
        val minimum = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val output = try {
            AudioTrack(AudioManager.STREAM_MUSIC, SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, 16384), AudioTrack.MODE_STREAM)
        } catch (e: Exception) {
            return
        }
        if (output.state != AudioTrack.STATE_INITIALIZED) {
            output.release()
            return
        }
        track = output
        running = true
        output.play()
        thread = Thread(Runnable {
            val block = 1024
            val data = ShortArray(block * 2)
            val acc = FloatArray(block * 2)
            val dsp = HashMap<Int, ClipDsp>()
            var frame = Math.round(seconds.toDouble() * SAMPLE_RATE)
            try {
                while (running) {
                    val s = scene ?: break
                    mixAudio(s, AudioCache.lookup(s), frame, data, block, acc, dsp)
                    var l = 0
                    var r = 0
                    for (i in 0 until block) {
                        l = Math.max(l, Math.abs(data[i * 2].toInt()))
                        r = Math.max(r, Math.abs(data[i * 2 + 1].toInt()))
                    }
                    levelLeft = l / 32768f
                    levelRight = r / 32768f
                    if (output.write(data, 0, data.size) <= 0) break
                    frame += block
                }
            } catch (e: IllegalStateException) {
                // the track was closed while writing
            }
        })
        thread?.start()
    }

    fun update(newScene: Scene) {
        scene = newScene
    }

    /** Timeline time currently being heard. */
    fun position(): Float {
        val output = track
        return if (output != null) from + output.playbackHeadPosition.toFloat() / SAMPLE_RATE
        else from + (android.os.SystemClock.uptimeMillis() - startedAt) / 1000f
    }

    fun stop() {
        running = false
        levelLeft = 0f
        levelRight = 0f
        val output = track
        track = null
        if (output != null) {
            try {
                output.pause()
                output.flush()
                thread?.join(500)
                output.release()
            } catch (e: Exception) {
                // already stopped
            }
        }
        thread = null
    }
}
