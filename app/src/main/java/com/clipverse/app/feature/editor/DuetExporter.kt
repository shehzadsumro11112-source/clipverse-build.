@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.editor

import android.content.Context
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Size
import androidx.media3.effect.Crop
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.clipverse.app.core.util.UploadException
import com.clipverse.app.feature.upload.VideoInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.resumeWithException

/**
 * Duet: the original video (left) and the person's own video (right) in one 720x1280 picture, side by side.
 * The sound of both videos is mixed. The result is as long as the shorter video.
 */
object DuetExporter {
    private const val W = 720
    private const val H = 1280

    suspend fun export(
        ctx: Context,
        original: File,
        originalInfo: VideoInfo,
        mine: File,
        mineInfo: VideoInfo,
        maxMs: Long,
        out: File,
        onProgress: (Int) -> Unit
    ) {
        val lengthMs = minOf(originalInfo.durationMs, mineInfo.durationMs, maxMs).coerceAtLeast(500L)

        fun item(f: File, info: VideoInfo): EditedMediaItem {
            val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(0).setEndPositionMs(lengthMs).build()
            val mi = MediaItem.Builder().setUri(Uri.fromFile(f)).setClippingConfiguration(clip).build()
            return EditedMediaItem.Builder(mi).setEffects(Effects(emptyList(), halfFrameEffects(info))).build()
        }

        val left = EditedMediaItemSequence.Builder(item(original, originalInfo)).build()
        val right = EditedMediaItemSequence.Builder(item(mine, mineInfo)).build()

        val settings = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>): Size = Size(W, H)
            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val x = if (inputId == 0) -1f else 1f
                return StaticOverlaySettings.Builder()
                    .setScale(0.5f, 1f)
                    .setOverlayFrameAnchor(x, 0f)
                    .setBackgroundFrameAnchor(x, 0f)
                    .build()
            }
        }
        val composition = Composition.Builder(listOf(left, right)).setVideoCompositorSettings(settings).build()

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

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            progressJob?.cancel()
                            if (cont.isActive) cont.resumeWithException(
                                UploadException("Could not create the Duet (${exportException.errorCodeName}). Try another video.")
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
                transformer.start(composition, out.absolutePath)
            }
        }
        onProgress(100)
    }

    /** Cut the middle strip (half of a 9:16 picture) out of the video and stretch it to the full frame; the compositor squeezes it back into its half. */
    private fun halfFrameEffects(info: VideoInfo): List<Effect> {
        val target = (W / 2f) / H
        val a = info.width.toFloat() / info.height.toFloat().coerceAtLeast(1f)
        val kx = if (a >= target) target / a else 1f
        val ky = if (a >= target) 1f else a / target
        return listOf(
            Crop(-kx, kx, -ky, ky),
            Presentation.createForWidthAndHeight(W, H, Presentation.LAYOUT_STRETCH_TO_FIT)
        )
    }
}
