@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Export options shown in the Export sheet. shortSide = 720 / 1080 / 2160 (works for portrait and landscape). */
enum class ExportQuality(val label: String, val tag: String, val shortSide: Int, val isPro: Boolean) {
    P720("720p", "Free", 720, false),
    P1080("1080p", "Go Pro", 1080, true),
    K4("4K", "Go Pro", 2160, true)
}

/**
 * Everything that renders video/audio files. Built on Media3 Transformer
 * (FFmpeg Kit is retired; its binaries are no longer on Maven Central).
 *
 * Transformer must be used from the main thread, so the suspend functions switch to Main.
 */
class ExportManager(context: Context) {

    private val context = context.applicationContext

    /** Renders the project (watermark for free users) into [out]. */
    suspend fun exportToFile(
        state: EditorState,
        quality: ExportQuality,
        watermark: Boolean,
        out: File,
        onProgress: (Int) -> Unit
    ): File {
        val composition = withContext(Dispatchers.IO) { buildComposition(state, quality, watermark) }
        withContext(Dispatchers.Main) { runTransformer(composition, out.absolutePath, onProgress) }
        return out
    }

    /**
     * "Photo to video": each photo becomes a clip with a slow zoom / pan (9:16, 720p).
     * mode: 0 zoom in, 1 zoom out, 2 pan, 3 mixed. Runs fully on the phone, no server.
     */
    suspend fun photosToVideo(files: List<File>, secPerPhoto: Float, mode: Int, out: File, onProgress: (Int) -> Unit): File {
        val comp = withContext(Dispatchers.IO) {
            val durUs = (secPerPhoto * 1_000_000f).toLong().coerceAtLeast(1_000_000L)
            val items = files.mapIndexed { i, f ->
                val m = if (mode == 3) i % 3 else mode
                val motion = MatrixTransformation { t ->
                    // t may be item-relative or cumulative: modulo keeps it correct either way
                    val p = ((t % durUs).toFloat() / durUs).coerceIn(0f, 1f)
                    android.graphics.Matrix().apply {
                        when (m) {
                            0 -> { val sc = 1f + 0.25f * p; postScale(sc, sc) }
                            1 -> { val sc = 1.25f - 0.25f * p; postScale(sc, sc) }
                            else -> { postScale(1.25f, 1.25f); postTranslate(-0.12f + 0.24f * p, 0f) }
                        }
                    }
                }
                EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f)))
                    .setDurationUs(durUs)
                    .setFrameRate(30)
                    .setEffects(
                        Effects(
                            emptyList(),
                            listOf(
                                Presentation.createForAspectRatio(9f / 16f, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                                Presentation.createForShortSide(720),
                                motion
                            )
                        )
                    ).build()
            }
            Composition.Builder(listOf(EditedMediaItemSequence.Builder(*items.toTypedArray()).build())).build()
        }
        withContext(Dispatchers.Main) { runTransformer(comp, out.absolutePath, onProgress) }
        return out
    }

    /** Pulls the audio track out of a video into the Music Library (app storage). */
    suspend fun extractAudio(videoUri: Uri, name: String = "Audio_${System.currentTimeMillis()}"): File {
        val out = File(MusicLibrary.dir(context), "$name.m4a")
        val item = EditedMediaItem.Builder(MediaItem.fromUri(videoUri)).setRemoveVideo(true).build()
        withContext(Dispatchers.Main) {
            runTransformer(
                composition = null, outPath = out.absolutePath, onProgress = {},
                single = item, audioOnly = true
            )
        }
        return out
    }

    // ------------------------------------------------------------ composition

    private fun buildComposition(state: EditorState, q: ExportQuality, watermark: Boolean): Composition {
        val short = q.shortSide

        // --- video sequence: one EditedMediaItem per clip (trim + speed + volume)
        val videoItems = state.clips.map { c ->
            val audioFx = mutableListOf<AudioProcessor>()
            val videoFx = mutableListOf<Effect>()
            if (c.speed != 1f) {
                audioFx += SonicAudioProcessor().apply { setSpeed(c.speed); setPitch(1f) }
                videoFx += SpeedChangeEffect(c.speed)
            }
            if (c.volume != 1f && c.volume > 0f) audioFx += volumeProcessor(c.volume)
            EditedMediaItem.Builder(
                MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()
                ).build()
            ).setRemoveAudio(c.volume == 0f).setEffects(Effects(audioFx, videoFx)).build()
        }
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(*videoItems.toTypedArray()).build())

        // --- background music sequence (starts at 0, trimmed to the video length)
        state.audio?.let { a ->
            val fx = if (a.volume != 1f) listOf(volumeProcessor(a.volume)) else emptyList()
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(a.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setEndPositionMs(minOf(a.durationMs, state.totalMs)).build()
                ).build()
            ).setRemoveVideo(true).setEffects(Effects(fx, emptyList())).build()
            sequences += EditedMediaItemSequence.Builder(item).build()
        }

        // --- voice-over sequence
        state.voice?.let { a ->
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(a.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setEndPositionMs(minOf(a.durationMs, state.totalMs)).build()
                ).build()
            ).setRemoveVideo(true).build()
            sequences += EditedMediaItemSequence.Builder(item).build()
        }

        // --- project-wide video effects: mirror, rotate, crop, filter, then resolution, overlays
        val effects = mutableListOf<Effect>()
        effects += projectVideoEffects(state)
        effects += Presentation.createForShortSide(short)

        val overlays = mutableListOf<TextureOverlay>()
        state.photo?.let { p -> photoOverlay(p.uri, short)?.let { overlays += it } }
        state.texts.forEach { overlays += TimedTextOverlay(it, it.sizeFrac * short) }
        if (watermark) overlays += watermarkOverlay(short)
        if (overlays.isNotEmpty()) effects += OverlayEffect(ImmutableList.copyOf(overlays))

        return Composition.Builder(sequences).setEffects(Effects(emptyList(), effects)).build()
    }

    private fun volumeProcessor(volume: Float) = ChannelMixingAudioProcessor().apply {
        putChannelMixingMatrix(ChannelMixingMatrix.create(1, 1).scaleBy(volume))
        putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(volume))
    }

    /** Photo sticker, bottom-right, ~28% of the short side, shown for the whole video. */
    private fun photoOverlay(uri: Uri, short: Int): TextureOverlay? {
        val bmp = runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return null
        val w = (short * 0.28f).toInt()
        val h = (w * bmp.height / bmp.width.toFloat()).toInt()
        val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
        val settings = StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(0.92f, -0.92f).setOverlayFrameAnchor(1f, -1f).build()
        return BitmapOverlay.createStaticBitmapOverlay(scaled, settings)
    }

    /** Free-tier watermark, top-right. */
    private fun watermarkOverlay(short: Int): TextureOverlay {
        val text = SpannableString("ClipVerse")
        val px = (short * 0.04f).toInt()
        text.setSpan(ForegroundColorSpan(0xB3FFFFFF.toInt()), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(AbsoluteSizeSpan(px), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        val settings = StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(0.94f, 0.94f).setOverlayFrameAnchor(1f, 1f).build()
        return object : TextOverlay() {
            override fun getText(presentationTimeUs: Long) = text
            override fun getOverlaySettings(presentationTimeUs: Long) = settings
        }
    }

    // ------------------------------------------------------------ run + save

    private suspend fun runTransformer(
        composition: Composition?,
        outPath: String,
        onProgress: (Int) -> Unit,
        single: EditedMediaItem? = null,
        audioOnly: Boolean = false
    ) = coroutineScope {
        var transformer: Transformer? = null
        val holder = ProgressHolder()
        val poller = launch {
            while (isActive) {
                delay(200)
                val t = transformer ?: continue
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
            }
        }
        try {
            suspendCancellableCoroutine<Unit> { cont ->
                val builder = Transformer.Builder(context)
                if (audioOnly) builder.setAudioMimeType(MimeTypes.AUDIO_AAC)
                else builder.setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                val t = builder.addListener(object : Transformer.Listener {
                    override fun onCompleted(c: Composition, r: ExportResult) { if (cont.isActive) cont.resume(Unit) }
                    override fun onError(c: Composition, r: ExportResult, e: ExportException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }).build()
                transformer = t
                if (composition != null) t.start(composition, outPath) else t.start(single!!, outPath)
                // Transformer.cancel() must run on its own (main) thread
                cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { t.cancel() } }
            }
            onProgress(100)
        } finally {
            poller.cancel()
        }
    }

    /** Copies the file into the public gallery: Movies/ClipVerse (Android 10+; older phones: the app's own Movies folder). */
    suspend fun saveToGallery(file: File): Uri? = withContext(Dispatchers.IO) {
        if (android.os.Build.VERSION.SDK_INT < 29) {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return@withContext null
            val copy = File(dir, "ClipVerse_${System.currentTimeMillis()}.mp4")
            file.copyTo(copy, overwrite = true)
            return@withContext Uri.fromFile(copy)
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "ClipVerse_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ClipVerse")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not save the file to the gallery")
        resolver.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os) } }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        uri
    }
}

/** Text that is only visible between item.startMs..item.endMs of the export timeline. */
private class TimedTextOverlay(private val item: TextItem, sizePx: Float) : TextOverlay() {
    private val visible = buildSpan(item, sizePx)
    private val hidden = SpannableString(" ")
    // NDC: y = +1 is the top of the frame, so flip our 0(top)..1(bottom) value
    private val settings = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, 1f - 2f * item.y).setOverlayFrameAnchor(0f, 0f).build()

    override fun getText(presentationTimeUs: Long): SpannableString =
        if (presentationTimeUs / 1000 in item.startMs until item.endMs) visible else hidden

    override fun getOverlaySettings(presentationTimeUs: Long) = settings

    private fun buildSpan(item: TextItem, px: Float): SpannableString {
        val style = styleFor(item)
        val s = SpannableString(item.text)
        val flag = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        s.setSpan(ForegroundColorSpan(item.colorArgb ?: style.color.toArgb()), 0, s.length, flag)
        s.setSpan(AbsoluteSizeSpan(px.toInt()), 0, s.length, flag)
        s.setSpan(TypefaceSpan(fontSpecs[item.fontIndex.coerceIn(0, fontSpecs.lastIndex)].android), 0, s.length, flag)
        val face = when {
            style.bold && style.italic -> android.graphics.Typeface.BOLD_ITALIC
            style.bold -> android.graphics.Typeface.BOLD
            style.italic -> android.graphics.Typeface.ITALIC
            else -> android.graphics.Typeface.NORMAL
        }
        s.setSpan(StyleSpan(face), 0, s.length, flag)
        style.bg?.let { s.setSpan(BackgroundColorSpan(it.toArgb()), 0, s.length, flag) }
        return s
    }
}
