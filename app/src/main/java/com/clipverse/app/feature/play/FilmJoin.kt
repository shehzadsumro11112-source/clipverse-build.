package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Puts clips one after the other into one film, with a picture at the end. Everything happens on the phone. */
@UnstableApi
object FilmJoin {
    suspend fun make(ctx: Context, clips: List<File>, end: Bitmap?, endMs: Long, out: File, onProgress: (Int) -> Unit) {
        out.parentFile?.mkdirs(); out.delete(); val png = File(out.parentFile, out.nameWithoutExtension + "_end.png")
        if (end != null) withContext(Dispatchers.IO) { png.outputStream().use { end.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        try {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Unit> { cont ->
                    val main = Handler(Looper.getMainLooper()); val size: List<Effect> = listOf(Presentation.createForWidthAndHeight(PlayEngine.W, PlayEngine.H, Presentation.LAYOUT_SCALE_TO_FIT))
                    val items = clips.map { EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(it))).setEffects(Effects(emptyList(), size)).build() }.toMutableList()
                    if (end != null) items += EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(png)).setImageDurationMs(endMs).build()).setFrameRate(30).setEffects(Effects(emptyList(), size)).build()
                    val seq = EditedMediaItemSequence.Builder(*items.toTypedArray()).experimentalSetForceAudioTrack(true).build()
                    // a slow phone may need long for the first picture: that is no reason to stop
                    val t = Transformer.Builder(ctx).setMaxDelayBetweenMuxerSamplesMs(120_000L).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(5_500_000).build()).build())
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) { main.removeCallbacksAndMessages(null); if (cont.isActive) cont.resume(Unit) }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { main.removeCallbacksAndMessages(null); if (cont.isActive) cont.resumeWithException(exportException) }
                        }).build()
                    t.start(Composition.Builder(listOf(seq)).build(), out.path)
                    val holder = ProgressHolder()
                    val tick = object : Runnable { override fun run() { if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress); main.postDelayed(this, 250) } }
                    main.post(tick); cont.invokeOnCancellation { main.removeCallbacksAndMessages(null); main.post { t.cancel() } }
                }
            }
            if (out.length() <= 0) throw IllegalStateException("empty film")
        } finally { png.delete() }
    }
}
