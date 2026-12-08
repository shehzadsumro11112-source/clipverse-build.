package com.clipverse.app.feature.proeditor

import android.content.Context
import android.media.*
import android.net.Uri
import java.io.ByteArrayOutputStream

/** Decodes the clip's sound to 16-bit PCM, reverses it and encodes it to AAC. */
object ReverseAudio {
    class Track(val format: MediaFormat, val samples: List<Pair<ByteArray, MediaCodec.BufferInfo>>)

    fun make(ctx: Context, uri: Uri, startUs: Long, endUs: Long): Track? {
        val ex = MediaExtractor()
        var rate = 0
        var channels = 0
        val pcm = ByteArrayOutputStream()
        try {
            ex.setDataSource(ctx, uri, null)
            val index = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
            } ?: return null
            val input = ex.getTrackFormat(index)
            ex.selectTrack(index)
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME)!!)
            run(decoder, input, 0, feed = { buf ->
                val size = ex.readSampleData(buf, 0)
                if (size < 0 || ex.sampleTime >= endUs) null
                else (size to ex.sampleTime).also { ex.advance() }
            }, take = { data, info, f ->
                rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                check(!f.containsKey(MediaFormat.KEY_PCM_ENCODING) ||
                    f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_16BIT)
                if (info.presentationTimeUs in startUs until endUs) pcm.write(data)
            })
        } finally {
            ex.release()
        }
        if (channels !in 1..2 || pcm.size() == 0) return null

        // reverse whole sample frames, so left and right stay in place
        val src = pcm.toByteArray()
        val step = 2 * channels
        val frames = src.size / step
        val rev = ByteArray(frames * step)
        for (i in 0 until frames) System.arraycopy(src, (frames - 1 - i) * step, rev, i * step, step)

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
        }
        var outFormat: MediaFormat? = null
        val samples = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var pos = 0
        run(MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC), format,
            MediaCodec.CONFIGURE_FLAG_ENCODE, feed = { buf ->
                if (pos >= rev.size) null else {
                    val size = minOf(buf.capacity() / step * step, rev.size - pos)
                    buf.put(rev, pos, size)
                    val time = (pos / step) * 1_000_000L / rate
                    pos += size
                    size to time
                }
            }, take = { data, info, f ->
                outFormat = f
                val copy = MediaCodec.BufferInfo()
                copy.set(0, data.size, info.presentationTimeUs, info.flags)
                samples.add(data to copy)
            })
        return outFormat?.let { Track(it, samples) }
    }

    /** Runs one codec to the end. [feed] returns (size, time) or null when there is no more input. */
    private fun run(
        codec: MediaCodec, format: MediaFormat, flags: Int,
        feed: (java.nio.ByteBuffer) -> Pair<Int, Long>?,
        take: (ByteArray, MediaCodec.BufferInfo, MediaFormat) -> Unit
    ) {
        try {
            codec.configure(format, null, null, flags)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        buf.clear()
                        val next = feed(buf)
                        if (next == null) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else codec.queueInputBuffer(i, 0, next.first, next.second, 0)
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    idle = 0
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val buf = codec.getOutputBuffer(o)!!
                        buf.position(info.offset)
                        val data = ByteArray(info.size)
                        buf.get(data)
                        take(data, info, codec.outputFormat)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else check(++idle < 500) { "Audio codec stopped responding" }
            }
        } finally {
            codec.release()
        }
    }
}
