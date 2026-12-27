@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.editor

import android.content.Context
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.Crop
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextureOverlay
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
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Builds the final video from an [EditProject]: parts (trim/split) -> rotate -> crop -> size -> filter -> speed -> texts/stickers,
 * plus the music and the voice-over as extra sound tracks. Output: H.264 + AAC, about 2.5 Mbps.
 */
object EditorExporter {

    suspend fun export(ctx: Context, p: EditProject, onProgress: (Int) -> Unit): File = withContext(Dispatchers.Main) {
        val out = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.mp4")
        val (ow, oh) = p.outSize()
        val outMs = p.outDurationMs
        val overlayBitmap = withContext(Dispatchers.Default) { OverlayRenderer.render(p, ow, oh) }

        // ---- video (+ its own sound): one item per kept part ----
        val videoItems = p.segments.map { seg ->
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(seg.startMs)
                .setEndPositionMs(seg.endMs)
                .build()
            val item = MediaItem.Builder().setUri(Uri.fromFile(File(p.videoPath))).setClippingConfiguration(clip).build()
            EditedMediaItem.Builder(item)
                .setRemoveAudio(p.videoVolume == 0f)
                .setEffects(Effects(audioProcessors(if (p.videoVolume == 0f) 1f else p.videoVolume, p.speed, mix = p.videoVolume != 0f && (p.musicPath != null || p.voicePath != null)), videoEffects(p, ow, oh, overlayBitmap)))
                .build()
        }
        val sequences = ArrayList<EditedMediaItemSequence>()
        // its own sound is off: silence as long as the video, so a song starts exactly with the first picture and stays in stereo
        sequences.add(EditedMediaItemSequence.Builder(*videoItems.toTypedArray()).apply { if (p.videoVolume == 0f) experimentalSetForceAudioTrack(true) }.build())

        // ---- music + voice-over: separate sound-only tracks as long as the final video ----
        p.musicPath?.let { path ->
            sequences.add(soundSequence(path, outMs, p.musicVolume))
        }
        p.voicePath?.let { path ->
            sequences.add(soundSequence(path, outMs, p.voiceVolume))
        }

        val composition = Composition.Builder(sequences).build()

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
                                UploadException("Could not create your edited video (${exportException.errorCodeName}). Try again, or remove some effects.")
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
        overlayBitmap?.recycle()
        onProgress(100)
        out
    }

    private fun soundSequence(path: String, outMs: Long, volume: Float): EditedMediaItemSequence {
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(0).setEndPositionMs(outMs).build()
        val item = MediaItem.Builder().setUri(Uri.fromFile(File(path))).setClippingConfiguration(clip).build()
        val edited = EditedMediaItem.Builder(item)
            .setRemoveVideo(true)
            .setEffects(Effects(audioProcessors(volume, 1f), emptyList()))
            .build()
        return EditedMediaItemSequence.Builder(edited).build()
    }

    /** [mix]: the first sound decides for the whole mix, and many phones film with one microphone (old ones like a telephone, 8 kHz): it is made 48 kHz stereo, so a song stays as good as it is */
    private fun audioProcessors(volume: Float, speed: Float, mix: Boolean = false): List<AudioProcessor> {
        val list = ArrayList<AudioProcessor>()
        if (speed != 1f || mix) {
            val sonic = SonicAudioProcessor()
            sonic.setSpeed(speed)
            sonic.setPitch(1f)
            if (mix) sonic.setOutputSampleRateHz(48_000)
            list.add(sonic)
        }
        if (volume != 1f || mix) {
            val mixer = ChannelMixingAudioProcessor()
            mixer.putChannelMixingMatrix(ChannelMixingMatrix.create(1, if (mix) 2 else 1).scaleBy(volume))
            mixer.putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(volume))
            list.add(mixer)
        }
        return list
    }

    private fun videoEffects(p: EditProject, ow: Int, oh: Int, overlay: android.graphics.Bitmap?): List<Effect> {
        val fx = ArrayList<Effect>()

        if (p.rotation != 0) {
            // Media3 turns counter-clockwise, our rotation is clockwise
            fx.add(ScaleAndRotateTransformation.Builder().setRotationDegrees((360 - p.rotation).toFloat()).build())
        }
        if (p.cropAspect() != null) {
            val (rw, rh) = p.rotatedSize()
            val (cw, ch) = p.cropSize()
            val kx = cw / rw
            val ky = ch / rh
            fx.add(Crop(-kx, kx, -ky, ky))
        }
        fx.add(Presentation.createForWidthAndHeight(ow, oh, Presentation.LAYOUT_SCALE_TO_FIT))

        when (p.filterId) {
            "bright" -> fx.add(Brightness(0.15f))
            "dark" -> fx.add(Brightness(-0.15f))
            "bw" -> fx.add(HslAdjustment.Builder().adjustSaturation(-100f).build())
            "vintage" -> {
                fx.add(HslAdjustment.Builder().adjustSaturation(-30f).build())
                fx.add(RgbAdjustment.Builder().setRedScale(1.1f).setBlueScale(0.8f).build())
            }
            "warm" -> fx.add(RgbAdjustment.Builder().setRedScale(1.12f).setBlueScale(0.9f).build())
            "cool" -> fx.add(RgbAdjustment.Builder().setRedScale(0.9f).setBlueScale(1.15f).build())
            "vivid" -> fx.add(HslAdjustment.Builder().adjustSaturation(50f).build())
            "fade" -> {
                fx.add(Contrast(-0.15f))
                fx.add(Brightness(0.04f))
            }
            "drama" -> {
                fx.add(Contrast(0.25f))
                fx.add(HslAdjustment.Builder().adjustSaturation(-10f).build())
            }
        }

        if (p.speed != 1f) fx.add(SpeedChangeEffect(p.speed))

        if (overlay != null) {
            fx.add(OverlayEffect(ImmutableList.of<TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(overlay))))
        }
        return fx
    }
}
