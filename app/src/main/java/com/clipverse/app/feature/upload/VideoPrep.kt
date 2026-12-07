@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.upload

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.clipverse.app.core.util.UploadException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What we know about the chosen video (width/height already include the phone's rotation). */
data class VideoInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long
) {
    val portrait: Boolean get() = height >= width
}

object VideoPrep {

    fun readInfo(ctx: Context, uri: Uri): VideoInfo? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) {
                val t = w; w = h; h = t
            }
            val size = try {
                ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            } catch (e: Exception) {
                0L
            }
            if (dur <= 0 || w <= 0 || h <= 0) null else VideoInfo(dur, w, h, size)
        } catch (e: Exception) {
            null
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
    }

    /** One picture of the video (for the thumbnail chooser). Small, so it is cheap. */
    suspend fun frameAt(ctx: Context, uri: Uri, ms: Long): Bitmap? = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val b = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@withContext null
            val maxSide = 480
            val scale = maxSide.toFloat() / maxOf(b.width, b.height)
            if (scale < 1f) Bitmap.createScaledBitmap(b, (b.width * scale).toInt().coerceAtLeast(1), (b.height * scale).toInt().coerceAtLeast(1), true) else b
        } catch (e: Exception) {
            null
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
    }

    /** true when the video track is H.264, which every phone and browser can play. */
    fun isH264(file: File): Boolean {
        val ex = android.media.MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).any {
                ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME) == MimeTypes.VIDEO_H264
            }
        } catch (e: Exception) {
            false
        } finally {
            ex.release()
        }
    }

    suspend fun copyToCache(ctx: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val out = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.mp4")
        val input = ctx.contentResolver.openInputStream(uri) ?: throw UploadException("Could not open the video.")
        input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        out
    }

    /** Same rule as the website: trimmed, bigger than 20 MB, over 5 Mbps or bigger than 1280 px -> make it lighter. */
    fun needsTranscode(info: VideoInfo, startMs: Long, endMs: Long): Boolean {
        val trimmed = startMs > 500 || endMs < info.durationMs - 500
        val seconds = (endMs - startMs) / 1000.0
        val heavy = info.sizeBytes > 20L * 1048576 ||
            (info.sizeBytes > 0 && seconds > 0 && info.sizeBytes * 8 / (info.durationMs / 1000.0) > 5e6) ||
            maxOf(info.width, info.height) > 1280
        return trimmed || heavy
    }

    /** Cuts [startMs, endMs] and makes the video H.264 / AAC, max 720p-class, about 2.5 Mbps. Runs on the main thread (Media3 rule). */
    suspend fun transcode(
        ctx: Context,
        uri: Uri,
        info: VideoInfo,
        startMs: Long,
        endMs: Long,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.Main) {
        val out = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.mp4")
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(endMs)
            .build()
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()

        // only shrink, never enlarge
        val videoEffects = ArrayList<androidx.media3.common.Effect>()
        if (info.portrait && info.height > 1280) videoEffects.add(Presentation.createForHeight(1280))
        else if (!info.portrait && info.height > 720) videoEffects.add(Presentation.createForHeight(720))
        val edited = EditedMediaItem.Builder(item)
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(ctx)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(2_500_000).build())
            .build()

        coroutineScope {
            suspendCancellableCoroutine<Unit> { cont ->
                var progressJob: Job? = null
                val transformer = Transformer.Builder(ctx)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            progressJob?.cancel()
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            progressJob?.cancel()
                            if (cont.isActive) cont.resumeWithException(
                                UploadException("Could not prepare this video (${exportException.errorCodeName}). Please try another video.")
                            )
                        }
                    })
                    .build()

                progressJob = launch {
                    val holder = ProgressHolder()
                    while (isActive) {
                        delay(300)
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress.coerceIn(0, 99))
                        }
                    }
                }
                cont.invokeOnCancellation {
                    progressJob?.cancel()
                    transformer.cancel()
                }
                transformer.start(edited, out.absolutePath)
            }
        }
        onProgress(100)
        out
    }
}
