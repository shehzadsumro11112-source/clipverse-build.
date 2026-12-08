package com.clipverse.app.feature.proeditor

import android.content.Context
import android.media.*
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Offline reverse: all-key-frame video written last-to-first, plus the sound reversed sample by sample. */
@OptIn(UnstableApi::class)
object ReverseVideo {
    suspend fun make(ctx: Context, uri: Uri, startMs: Long, endMs: Long, out: File): Boolean {
        val temp = File(out.path + ".tmp.mp4")
        try {
            withContext(Dispatchers.Main) { allKeyFrames(ctx, uri, startMs, endMs, temp) }
            return withContext(Dispatchers.IO) {
                // if the sound can't be processed, the video is still reversed (silent)
                val audio = runCatching { ReverseAudio.make(ctx, uri, startMs * 1000, endMs * 1000) }.getOrNull()
                writeBackwards(temp, out, audio)
                audio != null
            }
        } finally {
            temp.delete()
        }
    }

    private suspend fun allKeyFrames(ctx: Context, uri: Uri, startMs: Long, endMs: Long, out: File) =
        suspendCancellableCoroutine<Unit> { cont ->
            val settings = VideoEncoderSettings.Builder().setBitrate(12_000_000).setiFrameIntervalSeconds(0f).build()
            val t = Transformer.Builder(ctx)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setRequestedVideoEncoderSettings(settings).build())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { cont.resume(Unit) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        cont.resumeWithException(exportException)
                    }
                })
                .build()
            val clipping = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
            val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping).build()
            t.start(EditedMediaItem.Builder(item).setRemoveAudio(true).build(), out.path)
            cont.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { t.cancel() } }
        }

    private fun writeBackwards(src: File, out: File, audio: ReverseAudio.Track?) {
        val ex = MediaExtractor()
        var muxer: MediaMuxer? = null
        val meta = MediaMetadataRetriever()
        try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).first {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")
            }
            val format = ex.getTrackFormat(track)
            ex.selectTrack(track)
            val times = ArrayList<Long>()
            while (ex.sampleTime >= 0) {
                check(ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) { "Encoder did not make all key frames" }
                times.add(ex.sampleTime)
                ex.advance()
            }
            times.sort()
            meta.setDataSource(src.path)
            val rotation = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            m.setOrientationHint(rotation)
            val dst = m.addTrack(format)
            val audioDst = audio?.let { m.addTrack(it.format) }
            m.start()
            val buffer = ByteBuffer.allocate(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            val last = times.last()
            for (i in times.indices.reversed()) {
                ex.seekTo(times[i], MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val size = ex.readSampleData(buffer, 0)
                check(size > 0) { "Could not read a frame" }
                info.set(0, size, last - times[i], MediaCodec.BUFFER_FLAG_KEY_FRAME)
                m.writeSampleData(dst, buffer, info)
            }
            if (audio != null && audioDst != null) {
                for ((data, bi) in audio.samples) m.writeSampleData(audioDst, ByteBuffer.wrap(data), bi)
            }
            m.stop()
        } finally {
            runCatching { muxer?.release() }
            ex.release()
            meta.release()
        }
    }
}
