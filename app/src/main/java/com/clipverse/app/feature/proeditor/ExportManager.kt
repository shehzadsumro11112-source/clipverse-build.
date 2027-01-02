@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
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
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.TextureOverlay
import androidx.media3.common.VideoCompositorSettings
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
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
    /** Export settings chosen in the Export sheet: frame rate (0 = as the video) and High quality (more bitrate). */
    var fps: Int = 0
    var highQuality: Boolean = false
    private var videoBitrate: Int = 0
    /** more than Android's own file writer can count */
    private var bigFile = false
    internal var bigFrom = FilmSize.BIG_FILE               // (a test makes it small)
    /** Version 20: picture 2 of the overlap transitions (read from the files while exporting) */
    private var headFrames: ExportHeadFrames? = null

    private val context = context.applicationContext

    /** A short message for the person after an export that had to leave something out (null = all fine). */
    var note: String? = null

    /** Version 22.1: what really happened in the last export (mode, every try with its reason, counters). Shown in the app after EVERY export. */
    var report: ExportReport? = null
        private set
    /** Set by the "Re-export (software)" button: skip the GPU compositor, draw the video layers frame by frame (slower, uses one video decoder). */
    var forceCompat: Boolean = false
    /** for tests: only Android's own software decoders read the videos */
    internal var softDecoders: Boolean = false
    /** for tests: the first way ends with this */
    internal var failFirst: Exception? = null
    private var duck: Duck? = null                     // where the music goes down because somebody speaks
    @Volatile private var pipSettings: PipCompositorSettings? = null

    /** Renders the project (watermark for free users) into [out]. Never drops a layer silently: see [report]. */
    suspend fun exportToFile(
        state: EditorState,
        quality: ExportQuality,
        watermark: Boolean,
        out: File,
        onProgress: (Int) -> Unit
    ): File {
        com.clipverse.app.core.util.CrashReport.crumb("export start")
        note = null
        report = null
        duck = Duck.of(context, state)
        val compat = forceCompat
        forceCompat = false
        ExportProbe.reset()
        val film = FilmSize.isFilm(state.totalMs)
        val bits = FilmSize.videoBits(quality.shortSide, outputAspect(state), fps, highQuality, state.totalMs)
        videoBitrate = if (highQuality || film) bits.toInt() else 0
        bigFile = FilmSize.bytes(state.totalMs, bits) > bigFrom
        val layers = state.overlays.take(TimelineLayout.MaxOverlays)
        val expected = layers.size
        val blendOnly = layers.count { it.blend != 0 }
        // Video layers are the riskiest part for the phone's encoder, so try them in up to 4 ways:
        // 0 = the GPU puts them together; a transparent picture fills the wait before a layer starts and the rest after it. (Until 5.10.0 there was a second GPU way with
        //   Media3's "gaps": the pictures of a gap have another size than the layer, and then the film can be finished with wrong pictures in it, see [layerSize].)
        // (2, frames = true) = SOFTWARE compositing: the video layers are read frame by frame and drawn like pictures, so only ONE
        //   video decoder is needed. Slower, but it KEEPS every layer on phones where two video layers cannot run together.
        // (2, false) = export without separate video layers (blend layers still go through the blend effect). 3 = main video only.
        // The last two LEAVE LAYERS OUT: the report then says so in red.
        // A way that ends because the phone's own video decoder gave up is first tried once more with Android's own (software) decoders: slower, but nothing is left out.
        class Way(val mode: Int, val frames: Boolean = false, val soft: Boolean = false, val apart: Boolean = false)
        val apart = withContext(Dispatchers.IO) { stillAtACut(state) }
        if (apart) com.clipverse.app.core.util.CrashReport.crumb("export: picture stands still at a cut, sound goes apart")
        val ways = ArrayDeque(when {
            state.overlays.none { it.blend == 0 } -> listOf(Way(2), Way(3))
            compat -> listOf(Way(2, true), Way(2), Way(3))
            else -> listOf(Way(0), Way(2, true), Way(2), Way(3))
        })
        val attempts = ArrayList<ExportAttempt>()
        val probe = ArrayList<String>()
        if (compat) probe += "Software compositing was chosen by the person (Re-export button)."
        // how much of its picture each green-screen key keeps: a key that removes everything makes the layer vanish in preview AND export
        withContext(Dispatchers.IO) {
            layers.forEachIndexed { i, o ->
                probe += mediaInfoLine(i, o)
                if (o.chroma) probe += keyCheckLine(i, o)
            }
        }
        var lastError: Exception? = null
        headFrames?.close()
        headFrames = ExportHeadFrames(context)
        // transitions: read picture 2 of every cut now, so no extra video decoder runs during the export
        val cuts = overlapCutsOf(state.clips)
        if (cuts.isNotEmpty()) {
            val got = withContext(Dispatchers.IO) { runCatching { headFrames?.prefetch(cuts) ?: 0 }.getOrDefault(0) }
            probe += "transitions: ${cuts.size}, pictures read before the export: $got"
        }
        while (ways.isNotEmpty()) {
            val way = ways.removeFirst(); val mode = way.mode; val frames = way.frames
            val label = modeLabel(mode, frames) + (if (way.soft) ", Android's own decoders" else "") + if (way.apart) ", sound apart" else ""
            try {
                pipSettings = null
                ExportProbe.reset()
                val composition = withContext(Dispatchers.IO) { buildComposition(state, quality, watermark, mode, frames, apart || way.apart) }
                failFirst?.let { failFirst = null; throw it }
                withContext(Dispatchers.Main) { runTransformer(composition, out.absolutePath, onProgress, soft = way.soft) }
                // The export "succeeded". Make sure the compositor really asked for every video layer: a layer it never saw is NOT in the file.
                val ps = pipSettings
                ps?.problem(state.totalMs)?.let { throw IllegalStateException(it) }
                attempts += ExportAttempt(label, true, "done")
                if (ps != null) probe += ps.summary()
                if (layers.any { it.chroma }) probe += "green-screen shader frames drawn by the export: ${ExportProbe.fxFrames.get()}"
                val r = makeReport(mode, frames, expected, blendOnly, attempts, probe)
                report = r
                note = if (r.mode == "FULL") null else r.headline
                headFrames?.close()
                return out
            } catch (e: kotlinx.coroutines.CancellationException) {
                headFrames?.close()
                throw e
            } catch (e: Exception) {
                lastError = e
                attempts += ExportAttempt(label, false, describe(e))
                android.util.Log.e("ClipVerseExport", "export mode $mode (frames=$frames soft=${way.soft}) failed", e)
                com.clipverse.app.core.util.CrashReport.crumb("export: $label failed: " + describe(e))
                runCatching { out.delete() }
                if (!way.soft && decoderGaveUp(e)) { ways.addFirst(Way(mode, frames, soft = true, apart = way.apart)); delay(500) }
                else if (!way.apart && !apart && generateSequence(e as Throwable?) { it.cause }.any { "no output sample" in it.message.orEmpty() }) ways.addFirst(Way(mode, frames, way.soft, apart = true))
            }
        }
        headFrames?.close()
        report = ExportReport(
            mode = "FAILED", ok = false,
            headline = "RED: the export failed in every mode. Nothing was saved.",
            expected = expected, kept = 0, attempts = attempts, probe = probe
        )
        throw lastError ?: IllegalStateException("Export failed")
    }

    /**
     * Does the picture of a clip stand still before the cut, while the sound goes on? (The sound of a file is longer than its picture, or a screen was recorded on which nothing moved.)
     * Media3 writes the sound at most half a second ahead of the picture, and the next picture comes from the next clip, which begins only when the sound of this one is written:
     * the two wait for each other and the export ends with an error (2 January 2027, film of three hours). Then the sound of the clips gets a track of its own.
     */
    private fun stillAtACut(s: EditorState): Boolean = s.clips.dropLast(1).any { c -> c.volume > 0f && hasAudio(c.uri) && c.endMs - lastPicture(c.uri, c.startMs, c.endMs) > 300L * c.speed }

    /** When the last picture before [endMs] begins (ms of the file). */
    private fun lastPicture(uri: Uri, startMs: Long, endMs: Long): Long {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(context, uri, null)
            val t = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") } ?: return endMs
            ex.selectTrack(t); ex.seekTo(endMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var last = startMs; var n = 0; var after = 0
            while (ex.sampleTime >= 0L && n++ < 20_000 && after < 8) {                 // (pictures are not always stored in their order: look at a few more)
                val ms = ex.sampleTime / 1000L
                if (ms < endMs) last = maxOf(last, ms) else after++
                if (!ex.advance()) break
            }
            last
        } catch (e: Exception) { endMs } finally { runCatching { ex.release() } }
    }

    private val audioKnown = HashMap<String, Boolean>()

    /** Does this file have a sound track? A video-only file (many green-screen clips) must never get an audio-only item: Media3 stops with "Asset loader error". */
    private fun hasAudio(uri: Uri): Boolean = synchronized(audioKnown) {
        audioKnown.getOrPut(uri.toString()) {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(context, uri, null)
                (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            } catch (e: Exception) { true } finally { runCatching { ex.release() } }
        }
    }

    private fun modeLabel(mode: Int, frames: Boolean): String = when {
        mode == 0 -> "GPU compositor"
        mode == 2 && frames -> "software compositing"
        mode == 2 -> "without separate video layers"
        else -> "main video only"
    }

    private fun decoderGaveUp(e: Throwable) = (e as? ExportException)?.errorCode in setOf(
        ExportException.ERROR_CODE_DECODER_INIT_FAILED, ExportException.ERROR_CODE_DECODING_FAILED, ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    )

    private fun describe(e: Throwable): String {
        val code = (e as? ExportException)?.errorCodeName
        val msg = (e.message ?: "").replace('\n', ' ').take(140)
        return (if (code != null) "$code " else "") + e.javaClass.simpleName + (if (msg.isEmpty()) "" else ": $msg")
    }

    private fun makeReport(mode: Int, frames: Boolean, expected: Int, blendOnly: Int, attempts: List<ExportAttempt>, probe: List<String>): ExportReport {
        // how many of the project's video layers are really inside the file for the mode that finished
        val kept = when {
            mode == 0 -> expected
            mode == 2 && frames -> expected
            mode == 2 -> blendOnly
            else -> 0
        }
        val firstFail = attempts.firstOrNull { !it.ok }
        val why = if (firstFail == null) "" else " Reason: ${firstFail.label} failed - ${firstFail.detail}."
        val t = when {
            mode == 3 -> Triple("MAIN_ONLY", false, "RED: only the main video was exported. Overlays, texts, pictures and music are NOT in the file.$why")
            kept < expected -> Triple(if (kept == 0) "NO_OVERLAY" else "PARTIAL", false, "RED: only $kept of $expected overlay layers are in the file.$why")
            firstFail != null && frames -> Triple("FALLBACK", true, "All $expected overlay layers are in the file (software compositing).$why")
            expected == 0 -> Triple("FULL", true, "No video layers in this project.")
            else -> Triple("FULL", true, "All $expected overlay layers are in the file.")
        }
        return ExportReport(t.first, t.second, t.third, expected, kept, attempts.toList(), probe.toList())
    }

    /** "layer 1 file: video/avc 1080x1920 30fps 8.0Mbps rot0 | audio/mp4a-latm" - what the phone has to decode for this layer (helps to find why a layer fails). */
    private fun mediaInfoLine(i: Int, o: OverlayClip): String {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(context, o.uri, null)
            val parts = (0 until ex.trackCount).map { t ->
                val f = ex.getTrackFormat(t)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    fun num(k: String) = if (f.containsKey(k)) f.getInteger(k) else -1
                    val fr = if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrElse { runCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }.getOrDefault(-1) } else -1
                    val br = num(MediaFormat.KEY_BIT_RATE)
                    mime + " " + num(MediaFormat.KEY_WIDTH) + "x" + num(MediaFormat.KEY_HEIGHT) + " " + fr + "fps " +
                        (if (br > 0) "%.1fMbps".format(br / 1_000_000f) else "?Mbps") + " rot" + num(MediaFormat.KEY_ROTATION)
                } else mime
            }
            "layer ${i + 1} file: " + parts.joinToString(" | ") + " | used " + (o.endMs - o.startMs) + " ms at x" + o.speed
        } catch (e: Exception) {
            "layer ${i + 1} file: info failed (${e.javaClass.simpleName})"
        } finally {
            runCatching { ex.release() }
        }
    }

    /** "layer 1: key keeps 12.4% of the picture" - from the middle frame of the layer, using the same key maths as the shader. */
    private fun keyCheckLine(i: Int, o: OverlayClip): String {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, o.uri)
            val mid = (o.startMs + (o.endMs - o.startMs) / 2L) * 1000L
            val full = r.getFrameAtTime(mid, MediaMetadataRetriever.OPTION_CLOSEST) ?: return "layer ${i + 1}: key check - no frame"
            val w = minOf(full.width, 360)
            val h = maxOf(1, full.height * w / full.width)
            val bmp = if (w != full.width) Bitmap.createScaledBitmap(full, w, h, true) else full
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            val fx = overlayFxFor(o, withMask = false) ?: return "layer ${i + 1}: key check - no key"
            val pct = ChromaCpu.keptPercent(px, w, h, fx)
            val warn = if (pct < 0.5f) "  <-- this key removes (almost) the whole picture: pick the background colour only" else ""
            return "layer ${i + 1}: green-screen key keeps ${"%.1f".format(pct)}% of the picture$warn"
        } catch (e: Exception) {
            return "layer ${i + 1}: key check failed (${e.javaClass.simpleName})"
        } finally {
            runCatching { r.release() }
        }
    }

    /**
     * "Photo to video": each photo becomes a clip with a slow zoom / pan (9:16, 720p).
     * mode: 0 zoom in, 1 zoom out, 2 pan, 3 mixed, 4 no motion (the picture keeps its own shape; used by Freeze frame).
     * Runs fully on the phone, no server.
     */
    suspend fun photosToVideo(files: List<File>, secPerPhoto: Float, mode: Int, out: File, onProgress: (Int) -> Unit): File {
        val comp = withContext(Dispatchers.IO) {
            val durUs = (secPerPhoto * 1_000_000f).toLong().coerceAtLeast(1_000_000L)
            val items = files.mapIndexed { i, f ->
                if (mode == 4) {
                    // still picture: no zoom / pan, and the output has the same shape as the picture (not cropped to 9:16)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.absolutePath, bounds)
                    val w = (bounds.outWidth and 1.inv()).coerceAtLeast(2)
                    val h = (bounds.outHeight and 1.inv()).coerceAtLeast(2)
                    return@mapIndexed EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f)))
                        .setDurationUs(durUs)
                        .setFrameRate(30)
                        .setEffects(Effects(emptyList(), listOf<Effect>(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT))))
                        .build()
                }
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

    /**
     * Freeze frame: takes the exact frame at [atSourceMs] of [uri] (scaled down if its short side is over 1080) and turns it
     * into a silent mp4 of [seconds] with photosToVideo(mode 4). Returns the picture size, or null if no frame could be read.
     */
    suspend fun freezeFrame(uri: Uri, atSourceMs: Long, seconds: Float, out: File): Pair<Int, Int>? {
        val jpg = File(context.cacheDir, "freeze_${System.currentTimeMillis()}.jpg")
        val size = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                var bmp = r.getFrameAtTime(atSourceMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) ?: return@withContext null
                val shortSide = minOf(bmp.width, bmp.height)
                if (shortSide > 1080) {
                    val k = 1080f / shortSide
                    bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(2), (bmp.height * k).toInt().coerceAtLeast(2), true)
                }
                jpg.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                (bmp.width and 1.inv()).coerceAtLeast(2) to (bmp.height and 1.inv()).coerceAtLeast(2)
            } catch (e: Exception) {
                null
            } finally {
                try { r.release() } catch (_: Exception) {}
            }
        } ?: return null
        try {
            out.parentFile?.mkdirs()
            photosToVideo(listOf(jpg), seconds, 4, out) { }
        } finally {
            jpg.delete()
        }
        return size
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

    private fun buildComposition(state: EditorState, q: ExportQuality, watermark: Boolean, mode: Int = 0, frames: Boolean = false, apart: Boolean = false): Composition {
        val short = q.shortSide

        // The overlay video (if any) is clamped to the project length.
        val pips = (if (mode >= 2) emptyList() else state.overlays.take(TimelineLayout.MaxOverlays).filter { it.blend == 0 }).map { o ->
            val room = (state.totalMs - o.timelineStartMs).coerceAtLeast(300L)
            o.copy(endMs = o.startMs + (minOf(o.lengthMs, room) * o.speed).toLong())
        }
        val pip = pips.firstOrNull()
        // The layers are put on the main video in the size of the finished film (its short side in pixels); for 4K not in more pixels than the main video has, but at least 1080.
        val canvas = if (short <= 1080) short else minOf(short, maxOf(1080, state.clips.maxOfOrNull { minOf(it.width, it.height) } ?: 0))
        val frame = outputAspect(state).let { a -> if (a >= 1f) Size((canvas * a).roundToInt(), canvas) else Size(canvas, (canvas / a).roundToInt()) }

        // --- video sequence: one EditedMediaItem per clip (trim + speed + volume)
        // Version 20: real overlap. The clips in state already overlap (hidden heads), so the sequence below has no gap and no black frame.
        val overlapCuts = overlapCutsOf(state.clips)
        // the first sound decides how the whole mix is made, and many phones film with one microphone: with a song every clip becomes 48 kHz stereo, so the song stays as good as it is
        val song = mode < 3 && (state.audio != null || state.extraAudios.isNotEmpty())
        val soundOnly = HashMap<Long, EditedMediaItem>()
        val pace = if (apart) SoundPace(state.clips.runningFold(0L) { t, c -> t + c.timelineMs }.zip(state.clips).filter { (_, c) -> c.volume > 0f && hasAudio(c.uri) }.map { (t, c) -> t until t + c.timelineMs }) else null
        val videoItems = state.clips.mapIndexed { ci, c ->
            val audioFx = mutableListOf<AudioProcessor>()
            val videoFx = mutableListOf<Effect>()
            if (c.denoise) audioFx += NoiseReduceProcessor()
            if (c.eq != 0) eqGains[c.eq.coerceIn(0, eqGains.lastIndex)].let { (bass, treble) -> audioFx += EqProcessor(bass, treble) }
            val pitch = voiceFxPitchOf(c.voiceFx)
            if (c.speed != 1f || pitch != 1f) audioFx += SonicAudioProcessor().apply { setSpeed(c.speed); setPitch(pitch) }
            if (c.speed != 1f) videoFx += SpeedChangeEffect(c.speed)
            // the transition into the NEXT clip is drawn on THIS main clip only (item level), so overlays / texts / pictures are never touched
            state.clips.getOrNull(ci + 1)?.let { nx ->
                val mine = overlapCuts.filter { it.nextId == nx.id }
                if (mine.isNotEmpty()) {
                    val clipStart = state.clips.take(ci).sumOf { it.timelineMs }
                    videoFx += OverlapTransitionEffect(mine, { us -> us / 1000L }, headFrames, clipStart)
                }
            }
            // zoom / move keyframes: without a video layer they run for the whole video below; with one they run on this clip
            if (pip != null && c.keyframes.isNotEmpty()) {
                val start = state.clips.takeWhile { it.id != c.id }.sumOf { it.timelineMs }
                videoFx += clipMotionEffect(listOf(c)) { us -> us / 1000L - start }
            }
            // With an overlay, crop / rotate / mirror / filter must act on the main video only (so the overlay is
            // placed on the finished frame, like in the preview). Without an overlay they stay project-wide below.
            if (pip != null) {
                videoFx += projectVideoEffects(state); clipGradeEffect(state, c)?.let { videoFx += it }                    // the filter of THIS clip
                // every picture of the main video has the size of the frame (see layerSize)
                videoFx += Presentation.createForWidthAndHeight(frame.width, frame.height, Presentation.LAYOUT_SCALE_TO_FIT)
                videoFx += clipLooks(state, onlyAt = state.clips.take(ci).sumOf { it.timelineMs })                          // and its effects, retouch, mask, animations: never on the layers
            }
            if (c.volume > 0f && song) audioFx += SonicAudioProcessor().apply { setOutputSampleRateHz(48_000) }
            if (c.volume > 0f && (c.volume != 1f || song)) audioFx += volumeProcessor(c.volume, song)
            EditedMediaItem.Builder(
                MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()
                ).build()
            ).let { b ->
                // the sound in a track of its own (see stillAtACut)
                if (pace != null && c.volume > 0f && hasAudio(c.uri)) soundOnly[c.id] = b.setRemoveVideo(true).setEffects(Effects(audioFx + pace.meter(state.clips.take(ci).sumOf { it.timelineMs }), emptyList())).build()
                b.setRemoveVideo(false).setRemoveAudio(c.volume == 0f || apart).setEffects(Effects(if (apart) emptyList() else audioFx, videoFx)).build()
            }
        }
        // the first clip is muted and a later one is not: without this the whole export fails ("The preceding MediaItem does not contain any audio track")
        val heard = state.clips.map { it.volume > 0f && hasAudio(it.uri) }
        val mainSequence = EditedMediaItemSequence.Builder(*videoItems.toTypedArray()).apply { if (!apart && heard.firstOrNull() == false && heard.any { it }) experimentalSetForceAudioTrack(true) }.build()
        val sequences = mutableListOf<EditedMediaItemSequence>()

        // --- overlay video sequences (picture-in-picture layers): layer i = input i + 1 (input 0 is the clock).
        // Media3 draws input 0 on TOP and the last video input at the BOTTOM. So the overlays come first (the layer added
        // last is on top) and the main video is the last video sequence, otherwise the main video would cover them.
        val layersTopFirst = pips.reversed()
        if (pips.isNotEmpty()) sequences += clockSequence(state.totalMs, clockRate(state))
        layersTopFirst.forEach { o ->
            val audioFx = mutableListOf<AudioProcessor>()
            val videoFx = mutableListOf<Effect>()
            if (o.speed != 1f) {
                audioFx += SonicAudioProcessor().apply { setSpeed(o.speed); setPitch(1f) }
                videoFx += SpeedChangeEffect(o.speed)
            }
            if (o.volume > 0f && song) audioFx += SonicAudioProcessor().apply { setOutputSampleRateHz(48_000) }
            if (o.volume > 0f && (o.volume != 1f || song)) audioFx += volumeProcessor(o.volume, song)
            // flip left <-> right on the overlay's own picture
            if (o.flipH) videoFx += ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build()
            // mask shape and / or green screen: makes pixels transparent, so the main video shows through
            overlayFxFor(o, withMask = true)?.let { videoFx += it }
            val size = layerSize(o)
            videoFx += Presentation.createForWidthAndHeight(size.width, size.height, Presentation.LAYOUT_STRETCH_TO_FIT)
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(o.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(o.startMs).setEndPositionMs(o.endMs).build()
                ).build()
            ).setRemoveAudio(o.volume == 0f || !hasAudio(o.uri)).setEffects(Effects(audioFx, videoFx)).build()
            val restMs = state.totalMs - o.timelineEndMs
            sequences += padSequence(item, o.timelineStartMs, restMs, size, o.volume > 0f && hasAudio(o.uri))
        }

        sequences += mainSequence
        if (soundOnly.isNotEmpty()) sequences += EditedMediaItemSequence.Builder().apply {
            if (state.clips.first().id !in soundOnly) experimentalSetForceAudioTrack(true)
            state.clips.forEach { c -> soundOnly[c.id]?.let { addItem(it) } ?: addGap(c.timelineMs * 1000L) }
        }.build()

        // --- background music sequence (starts at 0, trimmed to the video length)
        if (mode < 3) state.audio?.let { a ->
            val fx = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
            if (a.volume != 1f) fx += volumeProcessor(a.volume)
            fadeProcessorOrNull(a, minOf(a.durationMs, (state.totalMs - a.startMs).coerceAtLeast(300L)))?.let { fx += it }   // after the volume processor
            if (!a.waveform) duck?.let { fx += DuckProcessor(it, a.startMs) }
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(a.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(a.inMs)
                        .setEndPositionMs(a.inMs + minOf(a.durationMs, (state.totalMs - a.startMs).coerceAtLeast(300L))).build()
                ).build()
            ).setRemoveVideo(true).setEffects(Effects(fx, emptyList())).build()
            sequences += delayedSequence(item, a.startMs)
        }

        // --- extra music tracks (Pro): same rules as the first track
        if (mode < 3) state.extraAudios.forEach { a ->
            val len = minOf(a.durationMs, (state.totalMs - a.startMs).coerceAtLeast(300L))
            if (a.startMs >= state.totalMs) return@forEach
            val fx = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
            if (a.volume != 1f) fx += volumeProcessor(a.volume)
            fadeProcessorOrNull(a, len)?.let { fx += it }
            if (!a.waveform) duck?.let { fx += DuckProcessor(it, a.startMs) }
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(a.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(a.inMs).setEndPositionMs(a.inMs + len).build()
                ).build()
            ).setRemoveVideo(true).setEffects(Effects(fx, emptyList())).build()
            sequences += delayedSequence(item, a.startMs)
        }

        // --- Version 20: the sound of the head of every overlapped clip, playing under the end of the clip before it
        if (mode < 3) overlapCuts.forEach { oc ->
            val n = state.clips.firstOrNull { it.id == oc.nextId } ?: return@forEach
            if (n.volume <= 0f || !hasAudio(n.uri)) return@forEach
            val fx = mutableListOf<AudioProcessor>()
            if (n.denoise) fx += NoiseReduceProcessor()
            if (n.eq != 0) eqGains[n.eq.coerceIn(0, eqGains.lastIndex)].let { (bass, treble) -> fx += EqProcessor(bass, treble) }
            val pitch = voiceFxPitchOf(n.voiceFx)
            if (n.speed != 1f || pitch != 1f) fx += SonicAudioProcessor().apply { setSpeed(n.speed); setPitch(pitch) }
            if (n.volume != 1f) fx += volumeProcessor(n.volume)
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(n.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(n.startMs - n.ovSrcMs).setEndPositionMs(n.startMs).build()
                ).build()
            ).setRemoveVideo(true).setEffects(Effects(fx, emptyList())).build()
            sequences += delayedSequence(item, oc.startMs)
        }

        // --- compatibility mode: the sound of each video layer as its own audio sequence
        state.overlays.take(TimelineLayout.MaxOverlays).filter { mode < 3 && (frames || it.blend != 0) }.forEach { o ->
            if (o.volume <= 0f || o.timelineStartMs >= state.totalMs || !hasAudio(o.uri)) return@forEach
            val room = (state.totalMs - o.timelineStartMs).coerceAtLeast(300L)
            val end = o.startMs + (minOf(o.lengthMs, room) * o.speed).toLong()
            val fx = mutableListOf<AudioProcessor>()
            if (o.speed != 1f) fx += SonicAudioProcessor().apply { setSpeed(o.speed); setPitch(1f) }
            if (o.volume != 1f) fx += volumeProcessor(o.volume)
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(o.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(o.startMs).setEndPositionMs(end).build()
                ).build()
            ).setRemoveVideo(true).setEffects(Effects(fx, emptyList())).build()
            sequences += delayedSequence(item, o.timelineStartMs)
        }

        // --- voice-over sequence
        if (mode < 3) state.voice?.let { a ->
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(a.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setEndPositionMs(minOf(a.durationMs, (state.totalMs - a.startMs).coerceAtLeast(300L))).build()
                ).build()
            ).setRemoveVideo(true).let { b ->
                val vfx = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
                if (a.voiceFx != 0) vfx += SonicAudioProcessor().apply { setSpeed(1f); setPitch(voiceFxPitchOf(a.voiceFx)) }
                if (a.volume != 1f) vfx += volumeProcessor(a.volume)
                fadeProcessorOrNull(a, minOf(a.durationMs, (state.totalMs - a.startMs).coerceAtLeast(300L)))?.let { vfx += it }
                if (vfx.isNotEmpty()) b.setEffects(Effects(vfx, emptyList())) else b
            }.build()
            sequences += delayedSequence(item, a.startMs)
        }

        // --- project-wide video effects: mirror, rotate, crop, filter, then resolution, overlays
        val effects = mutableListOf<Effect>()
        pace?.let { effects += it.brake() }
        if (pip == null) {
            if (state.clips.any { it.keyframes.isNotEmpty() }) effects += clipMotionEffect(state.clips) { us -> us / 1000L }
            effects += projectVideoEffects(state)
            gradeRangesOf(state).let { if (it.isNotEmpty()) effects += gradeRangesEffect(it) { us -> us / 1000L } }   // per-clip filters, same shader as the preview
        }
        effects += Presentation.createForShortSide(short)
        if (pip == null && mode < 3) effects += clipLooks(state)
        if (fps in 10..59 && pip == null) effects += androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(fps.toFloat())      // (with layers the clock has this rate already)

        val overlays = mutableListOf<TextureOverlay>()
        val blendEffects = mutableListOf<Effect>()
        if (mode < 3) {
            val aspect = outputAspect(state)
            val frameW = if (aspect >= 1f) short * aspect else short.toFloat()
            state.overlays.take(TimelineLayout.MaxOverlays).forEach { o ->
                if (!(frames || o.blend != 0)) return@forEach
                val room = (state.totalMs - o.timelineStartMs).coerceAtLeast(300L)
                val clamped = o.copy(endMs = o.startMs + (minOf(o.lengthMs, room) * o.speed).toLong())
                val want = (o.scale * frameW).coerceAtLeast(1f)
                val w = want.roundToInt().coerceIn(16, 2048)
                val h = (w * o.height / o.width.coerceAtLeast(1).toFloat()).roundToInt().coerceIn(16, 2048)
                val layer = VideoFrameOverlay(context, clamped, w, h, grow = want / w, frame = Size(frameW.roundToInt(), (frameW / aspect).roundToInt()))
                if (o.blend != 0 || o.chroma) blendEffects += BlendEffect(layer) else overlays += layer      // a keyed layer needs the blend shader
            }
        }
        if (mode < 3) state.images.forEach { l ->
            val lay = l.copy(endMs = minOf(l.endMs, maxOf(l.startMs + 100L, state.totalMs)))
            val ov = imageLayerOverlay(lay, state, short)
            if (ov is TimedImageOverlay && l.blend != 0) blendEffects += BlendEffect(ov) else ov?.let { overlays += it }
        }
        val bar = Movie.barPart(state.bars, outputAspect(state))
        if (mode < 3 && bar > 0f) { overlays += CinemaBar(bar, top = true); overlays += CinemaBar(bar, top = false) }
        if (mode < 3) Movie.lanes(state.texts.filter { it.kind != TextKind.CAPTION }).forEach { lane -> overlays += TextLaneOverlay(lane.map { TimedText(it, it.sizeFrac * short) }) }
        val caps = state.texts.filter { it.kind == TextKind.CAPTION }
        if (mode < 3 && caps.isNotEmpty()) overlays += CaptionTrackOverlay(caps, short)
        if (watermark) overlays += watermarkOverlay(short)
        effects += blendEffects                       // blended layers sit under the texts / stickers
        overlays.chunked(14).forEach { effects += OverlayEffect(ImmutableList.copyOf(it)) }        // Media3 refuses more than 15 in one effect

        // The writer for big files counts the time of the sound in 1/48000 s and rounds every piece: with 44.1 kHz the sound came 4 seconds late at the end of three hours. With 48 kHz nothing is rounded.
        val sound = if (bigFile) listOf<AudioProcessor>(SonicAudioProcessor().apply { setOutputSampleRateHz(48_000) }) else emptyList()
        val builder = Composition.Builder(sequences).setEffects(Effects(sound, effects))
        if (pips.isNotEmpty()) {
            val ps = PipCompositorSettings(layersTopFirst, layersTopFirst.map { layerSize(it) }, frame)
            pipSettings = ps
            builder.setVideoCompositorSettings(ps)
        }
        return builder.build()
    }

    /**
     * What belongs to the picture of a clip besides its filter: old effects, retouch, the effects library, masks, In / Out animations; in the order of the preview.
     * [onlyAt] = only the clip that starts at this moment (ms): with video layers they are drawn on the main clip itself, as in the preview. Before 5.10.1 they came
     * after the layers were put on, so "4 Screens" also showed the layer four times.
     */
    private fun clipLooks(state: EditorState, onlyAt: Long? = null): List<Effect> = buildList {
        val clock: TimelineClock = { us -> us / 1000L }
        fun mine(start: Long) = onlyAt == null || start == onlyAt
        fxRangesOf(state.clips).filter { mine(it.startMs) }.let { if (it.isNotEmpty()) add(FxEffect(it, clock)) }
        beautyRangesOf(state.clips).filter { mine(it.startMs) }.let { if (it.isNotEmpty()) add(BeautyEffect(it, clock)) }
        fxLibRangesOf(state.clips).filter { mine(it.startMs) }.let { if (it.isNotEmpty()) add(FxLibEffect(it, clock)) }
        maskRangesOf(state.clips).filter { mine(it.startMs) }.let { if (it.isNotEmpty()) add(ClipMaskEffect(it, clock)) }
        animRangesOf(state.clips).filter { mine(it.startMs) }.let { if (it.isNotEmpty()) add(ClipAnimEffect(it, clock)) }
    }

    /**
     * The size of the pictures of a layer in the compositor: its own, at most 1920 on the long side. The empty pictures before and after it get the same size, and so do all
     * pictures of the main video among each other: when the size changes inside one stream, Media3 1.8.1 throws away pictures that the compositor still needs and
     * counts wrong from then on. Pictures of the main video then appeared inside the layer, or the export stood still (29 December 2026, cut with a transition below a layer).
     */
    private fun layerSize(o: OverlayClip): Size {
        val w = o.width.coerceAtLeast(2); val h = o.height.coerceAtLeast(2); val k = minOf(1f, 1920f / maxOf(w, h))
        fun even(v: Float) = ((v / 2f).roundToInt() * 2).coerceAtLeast(2)
        return Size(even(w * k), even(h * k))
    }

    private val rates = HashMap<String, Int>()

    /** Pictures per second of a video file as its header says it (0 = it does not say). */
    private fun frameRate(uri: Uri): Int = synchronized(rates) {
        rates.getOrPut(uri.toString()) {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(context, uri, null)
                (0 until ex.trackCount).map { ex.getTrackFormat(it) }.firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") && it.containsKey(MediaFormat.KEY_FRAME_RATE) }
                    ?.let { f -> runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrElse { runCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }.getOrDefault(0) } } ?: 0
            } catch (e: Exception) { 0 } finally { runCatching { ex.release() } }
        }
    }

    /** Pictures per second of a film with video layers: what the person chose; else 60 when the main video has (about) 60; else 30. */
    private fun clockRate(state: EditorState): Int = if (fps in 10..60) fps else if (state.clips.any { frameRate(it.uri) in 50..70 }) 60 else 30

    /**
     * Input 0 of the GPU compositor: an invisible picture from the first to the last moment. Media3 takes the times of the finished film from input 0. Until 5.10.0 that was
     * the top layer: a layer that ended before the main video cut the picture of the whole film there (the sound went on), and the film had the frame rate of the layer.
     */
    private fun clockSequence(totalMs: Long, rate: Int): EditedMediaItemSequence = EditedMediaItemSequence.Builder(
        EditedMediaItem.Builder(MediaItem.Builder().setUri(transparentPng()).setImageDurationMs(totalMs).build()).setDurationUs(totalMs * 1000L).setFrameRate(rate).build()
    ).build()

    /**
     * Where and how big each overlay video is drawn. Media3 draws input 0 on top and the last video input at the bottom: input 0 is the invisible clock
     * (see [clockSequence]), inputs 1..n are the overlay layers (top-most first), the last input is the main video. Outside a layer's time
     * range its alpha is 0: that also hides the last picture of a layer that has ended.
     */
    private class PipCompositorSettings(private val layers: List<OverlayClip>, private val layerSizes: List<Size>, private val frame: Size) : VideoCompositorSettings {
        private var sizes: List<Size> = emptyList()
        // Version 22.1: how often the compositor asked for each input. A layer that was never asked for is NOT in the exported file.
        private val calls = HashMap<Int, Int>()
        private val visibleCalls = HashMap<Int, Int>()

        // the main video is the last video input (layers are inputs 1..n, drawn above it)
        override fun getOutputSize(inputSizes: List<Size>): Size {
            sizes = inputSizes
            return frame
        }

        override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
            if (inputId == 0) return StaticOverlaySettings.Builder().setAlphaScale(0f).build()      // the clock
            val o = layers.getOrNull(inputId - 1)
            val visible = o != null && presentationTimeUs >= o.timelineStartMs * 1000L && presentationTimeUs < o.timelineEndMs * 1000L
            synchronized(this) {
                calls[inputId] = (calls[inputId] ?: 0) + 1
                if (visible) visibleCalls[inputId] = (visibleCalls[inputId] ?: 0) + 1
            }
            if (o == null) return StaticOverlaySettings.Builder().build()   // the main video: fills the frame
            // position, size, turn, opacity at this moment: keyframes, fades and animations are all in lookAt()
            val l = o.lookAt(presentationTimeUs / 1000L)
            // Media3's scale 1 = the layer in its own pixels on the pixels of the main picture. A layer is [scale] of the frame wide, as in the preview, and keeps its shape.
            // (Until 5.10.0 scale 1 was taken for "fills the frame": a layer with other pixels than the main video came out too big or too small, one with another shape squashed.)
            val k = l.scale * frame.width / layerSizes[inputId - 1].width.toFloat()
            val size = layerSizes[inputId - 1]
            val (ax, ox) = Movie.anchor(l.x * 2f - 1f, size.width * k / frame.width); val (ay, oy) = Movie.anchor(1f - l.y * 2f, size.height * k / frame.height)
            return StaticOverlaySettings.Builder()
                .setScale(k, k)
                .setRotationDegrees(-l.rotation)
                .setBackgroundFrameAnchor(ax, ay)
                .setOverlayFrameAnchor(ox, oy)
                .setAlphaScale(if (visible) l.opacity else 0f)
                .build()
        }

        /** null = every layer that should be on screen was asked for and drawn at its time; else the reason it is missing from the file. */
        fun problem(totalMs: Long): String? {
            synchronized(this) {
                for ((i, o) in layers.withIndex()) {
                    if (o.timelineStartMs >= totalMs - 300L) continue          // starts at the very end: nothing to see
                    if ((calls[i + 1] ?: 0) == 0) return "video layer ${i + 1} never reached the GPU compositor (asked inputs: $calls)"
                    if ((visibleCalls[i + 1] ?: 0) == 0) return "video layer ${i + 1} was never drawn at its time (asked: ${calls[i + 1]}, drawn: 0)"
                }
            }
            return null
        }

        fun summary(): String = synchronized(this) { "compositor: input sizes=${sizes.map { "${it.width}x${it.height}" }} asked=$calls drawn=$visibleCalls" }
    }

    /** A sound that begins [startMs] into the video: silence (a gap) first, then the sound. */
    private fun delayedSequence(item: EditedMediaItem, startMs: Long): EditedMediaItemSequence {
        val b = EditedMediaItemSequence.Builder()
        // Version 22.1: an audio-only sequence that begins with a gap needs the audio track forced, or Media3 refuses it
        // ("If the first item in the sequence is a Gap, then forceAudioTrack or forceVideoTrack flag must be set")
        if (startMs > 0) { b.experimentalSetForceAudioTrack(true); b.addGap(startMs * 1000L) }
        b.addItem(item)
        return b.build()
    }

    /** A fully transparent 16x16 picture used to fill the time before a video layer starts. */
    private fun transparentPng(): Uri {
        val f = File(context.cacheDir, "transparent16.png")
        if (!f.exists() || f.length() == 0L) {
            val b = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
            f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        return Uri.fromFile(f)
    }

    /**
     * A video layer: the wait before it is a transparent picture (a video track all the way), and so is the rest of the film after it ([restMs]):
     * the compositor keeps the last picture of a stream that has ended, with the look it had then, so the layer would stay on the screen as a still picture.
     */
    private fun padSequence(item: EditedMediaItem, startMs: Long, restMs: Long, size: Size, hasAudio: Boolean): EditedMediaItemSequence {
        fun pad(ms: Long) = EditedMediaItem.Builder(MediaItem.Builder().setUri(transparentPng()).setImageDurationMs(ms).build()).setDurationUs(ms * 1000L).setFrameRate(30)
            .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(size.width, size.height, Presentation.LAYOUT_STRETCH_TO_FIT)))).build()
        val b = EditedMediaItemSequence.Builder()
        if (startMs > 0) {
            b.addItem(pad(startMs))
            if (hasAudio) b.experimentalSetForceAudioTrack(true)   // the picture has no sound: give it silence
        }
        b.addItem(item)
        if (restMs >= 34L) b.addItem(pad(restMs))
        return b.build()
    }

    /** The fade processor for a music / voice item, or null when no fade is set (then the export is exactly as before). */
    private fun fadeProcessorOrNull(a: AudioItem, itemLengthMs: Long): androidx.media3.common.audio.AudioProcessor? =
        if (a.fadeInMs <= 0L && a.fadeOutMs <= 0L) null else AudioFadeProcessor(a.fadeInMs, a.fadeOutMs, itemLengthMs)

    /** Slow camera move over one clip: zoom in / out, pan, pop. [durMs] = length of the clip on the timeline. */
    private fun motionEffect(kind: Int, durMs: Long): MatrixTransformation = object : MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
            val p = (presentationTimeUs / 1000f / durMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            val m = android.graphics.Matrix()
            when (kind) {
                1 -> { val s = 1f + 0.25f * p; m.postScale(s, s) }
                2 -> { val s = 1.25f - 0.25f * p; m.postScale(s, s) }
                3 -> { m.postScale(1.2f, 1.2f); m.postTranslate(0.2f * (1f - 2f * p), 0f) }
                4 -> { m.postScale(1.2f, 1.2f); m.postTranslate(-0.2f * (1f - 2f * p), 0f) }
                5 -> { val s = 1f + 0.15f * (1f - kotlin.math.abs(2f * p - 1f)); m.postScale(s, s) }
            }
            return m
        }
    }

    private fun volumeProcessor(volume: Float, stereo: Boolean = false) = ChannelMixingAudioProcessor().apply {
        putChannelMixingMatrix(ChannelMixingMatrix.create(1, if (stereo) 2 else 1).scaleBy(volume))
        putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(volume))
    }

    /** Photo sticker, bottom-right, ~28% of the short side, shown for the whole video. */
    /** A picture overlay drawn at its place, size, turn, flip and mask; visible only between its start and end. */
    private fun imageLayerOverlay(l: ImageLayer, state: EditorState, short: Int): TextureOverlay? {
        if (l.animated) return runCatching { gifOverlay(l, state, short) }.getOrNull()
        val bmp = runCatching { renderImageLayer(l, state, short) }.getOrNull() ?: return null
        return TimedImageOverlay(listOf(bmp), 0, l)
    }

    /** A GIF: one loop is drawn into a few dozen small frames (max ~60) and shown in turn. */
    private fun gifOverlay(l: ImageLayer, state: EditorState, short: Int): TextureOverlay? {
        val gif = GifFrames.open(java.io.File(l.uri.path ?: return null)) ?: return null
        val step = maxOf(66, gif.durationMs / 60)
        val count = (gif.durationMs / step).coerceIn(1, 60)
        val frames = ArrayList<android.graphics.Bitmap>(count)
        for (i in 0 until count) {
            val raw = gif.frameAt((i * step).toLong(), 360)
            val copy = raw.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            frames += renderImageLayer(l, state, short, copy, recycle = true) ?: continue
        }
        if (frames.isEmpty()) return null
        return TimedImageOverlay(frames, step, l)
    }

    private fun renderImageLayer(l: ImageLayer, state: EditorState, short: Int, given: android.graphics.Bitmap? = null, recycle: Boolean = true): android.graphics.Bitmap? {
        val src = given ?: run {
            val file = l.uri.path ?: return null
            android.graphics.BitmapFactory.decodeFile(file) ?: return null
        }
        val aspect = outputAspect(state)
        val frameW = if (aspect >= 1f) short * aspect else short.toFloat()   // the overlay is drawn at its pixel size
        val w = (l.scale * frameW).roundToInt().coerceIn(8, 4096)
        val h = (w * l.height / l.width.coerceAtLeast(1).toFloat()).roundToInt().coerceIn(8, 4096)
        val base = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(base)
        if (l.mask != 0) {
            val path = android.graphics.Path()
            val rect = android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat())
            if (l.mask == 1) path.addOval(rect, android.graphics.Path.Direction.CW)
            else { val r = 0.2f * minOf(w, h); path.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW) }
            canvas.clipPath(path)
        }
        val mx = android.graphics.Matrix().apply {
            postScale(w / src.width.toFloat(), h / src.height.toFloat())
            if (l.flipH) postScale(-1f, 1f, w / 2f, h / 2f)
        }
        canvas.drawBitmap(src, mx, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        if (l.rotation % 360f == 0f) return base
        val turn = android.graphics.Matrix().apply { postRotate(l.rotation) }
        return android.graphics.Bitmap.createBitmap(base, 0, 0, w, h, turn, true)
    }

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
        audioOnly: Boolean = false,
        soft: Boolean = false              // read the videos with Android's own decoders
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
                // default is 10 s without a new sample; two video decoders + a shader can start slower than that on some phones
                builder.setMaxDelayBetweenMuxerSamplesMs(if (bigFile) 120_000L else 45_000L)
                if (bigFile && !audioOnly && single == null) builder.setMuxerFactory(androidx.media3.transformer.InAppMp4Muxer.Factory())
                // a decoder that cannot be opened (another app or the preview still has it) is replaced by the next one of the phone
                val decoders = androidx.media3.transformer.DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true)
                if (soft || softDecoders) decoders.setMediaCodecSelector(androidx.media3.exoplayer.mediacodec.MediaCodecSelector.PREFER_SOFTWARE)
                builder.setAssetLoaderFactory(androidx.media3.transformer.DefaultAssetLoaderFactory(context, decoders.build(), androidx.media3.common.util.Clock.DEFAULT, null))
                if (audioOnly) builder.setAudioMimeType(MimeTypes.AUDIO_AAC)
                else {
                    builder.setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    if (videoBitrate > 0) builder.setEncoderFactory(
                        androidx.media3.transformer.DefaultEncoderFactory.Builder(context)
                            .setRequestedVideoEncoderSettings(androidx.media3.transformer.VideoEncoderSettings.Builder().setBitrate(videoBitrate).build()).build()
                    )
                }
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
        if (FilmSize.inGallery(file)) return@withContext withTimeoutOrNull(30_000L) {          // a film is there already: the gallery only has to hear about it
            suspendCancellableCoroutine { c -> android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("video/mp4")) { _, uri -> if (c.isActive) c.resume(uri) } }
        }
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

/** A picture that is only visible between layer.startMs..layer.endMs of the export timeline (alpha 0 outside). */
internal class TimedImageOverlay(private val frames: List<android.graphics.Bitmap>, private val stepMs: Int, private val l: ImageLayer) : BitmapOverlay(), BlendSource {
    override val mode: Int get() = l.blend
    override fun frame(presentationTimeUs: Long): android.graphics.Bitmap? = getBitmap(presentationTimeUs)
    override fun place(presentationTimeUs: Long): BlendPlace? =
        if (presentationTimeUs >= l.startMs * 1000L && presentationTimeUs < l.endMs * 1000L) BlendPlace(l.x, l.y, 1f, 0f, l.opacity) else null
    private val shown = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(l.x * 2f - 1f, 1f - l.y * 2f).setOverlayFrameAnchor(0f, 0f)
        .setAlphaScale(l.opacity).build()
    private val hidden = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    override fun getBitmap(presentationTimeUs: Long): android.graphics.Bitmap {
        if (frames.size == 1 || stepMs <= 0) return frames[0]
        val rel = (presentationTimeUs / 1000L - l.startMs).coerceAtLeast(0L)
        return frames[((rel / stepMs) % frames.size).toInt()]
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        if (presentationTimeUs >= l.startMs * 1000L && presentationTimeUs < l.endMs * 1000L) shown else hidden
}

/** Text that is only visible between item.startMs..item.endMs of the export timeline. */
/** One of the two black bars of [Movie.bars]: two black points, pulled to the size of the bar. */
private class CinemaBar(private val part: Float, private val top: Boolean) : BitmapOverlay() {
    private val black = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
    private var look: OverlaySettings = StaticOverlaySettings.Builder().build()
    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        val y = if (top) 1f else -1f
        look = StaticOverlaySettings.Builder().setScale(videoSize.width / 2f, videoSize.height * part / 2f).setBackgroundFrameAnchor(0f, y).setOverlayFrameAnchor(0f, y).build()
    }
    override fun getBitmap(presentationTimeUs: Long) = black
    override fun getOverlaySettings(presentationTimeUs: Long) = look
}

/** The texts of one lane (see [Movie.lanes]): only one of them is on the screen at a time, so they need one overlay and not one each. */
private class TextLaneOverlay(private val texts: List<TimedText>) : TextOverlay() {
    private val hidden = SpannableString(" ")
    private val away = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    private var frame = Size(1, 1)
    override fun configure(videoSize: Size) { super.configure(videoSize); frame = videoSize }
    private fun now(us: Long): TimedText? { val ms = us / 1000; return texts.firstOrNull { ms >= it.item.startMs && ms < it.item.endMs } }
    override fun getText(presentationTimeUs: Long): SpannableString = now(presentationTimeUs)?.getText(presentationTimeUs) ?: hidden
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val t = now(presentationTimeUs) ?: return away
        return t.getOverlaySettings(presentationTimeUs, getTextureSize(presentationTimeUs), frame)
    }
}

private class TimedText(val item: TextItem, private val sizePx: Float) {
    private val visible = buildSpan(item, sizePx)
    private val hidden = SpannableString(" ")
    private val typed = HashMap<Int, SpannableString>()
    private val isWordCaption = item.kind == TextKind.CAPTION && item.hiStart >= 0
    private val animated = item.isMoving   // animations or a motion-tracking path
    // NDC: y = +1 is the top of the frame, so flip our 0(top)..1(bottom) value
    private fun settingsFor(own: Size, frame: Size, scale: Float, alpha: Float = 1f, dx: Float = 0f, dy: Float = 0f): OverlaySettings {
        val (ax, ox) = Movie.anchor((item.x + dx) * 2f - 1f, own.width * scale / frame.width); val (ay, oy) = Movie.anchor(1f - 2f * (item.y + dy), own.height * scale / frame.height)
        return StaticOverlaySettings.Builder().setBackgroundFrameAnchor(ax, ay).setOverlayFrameAnchor(ox, oy)
            .setScale(scale, scale).setAlphaScale(alpha).setRotationDegrees(-item.rotation).build()
    }

    fun getText(presentationTimeUs: Long): SpannableString {
        val ms = presentationTimeUs / 1000
        if (ms !in item.startMs until item.endMs) return hidden
        if (animated && item.animIn == 6) {                       // typewriter: only the first letters
            val c = textAnimAt(item, ms).chars
            if (c < 1f) {
                val n = kotlin.math.ceil(c * item.text.length).toInt().coerceIn(1, item.text.length)
                return typed.getOrPut(n) { buildSpan(item.copy(text = item.text.substring(0, n)), sizePx) }
            }
        }
        return visible
    }

    fun getOverlaySettings(presentationTimeUs: Long, own: Size, frame: Size): OverlaySettings {
        if (animated) {
            val a = textAnimAt(item, presentationTimeUs / 1000)
            return settingsFor(own, frame, a.scale, a.alpha, a.dx, a.dy)
        }
        if (!isWordCaption) return settingsFor(own, frame, 1f)
        val t = (presentationTimeUs / 1000 - item.startMs).toFloat()
        if (t < 0f || t > 180f) return settingsFor(own, frame, 1f)
        val k = t / 180f
        val scale = 0.8f + 0.2f * k + 0.12f * kotlin.math.sin(Math.PI * k).toFloat()
        return settingsFor(own, frame, scale)
    }

    private fun buildSpan(item: TextItem, px: Float): SpannableString {
        val style = styleFor(item)
        val s = SpannableString(item.text)
        val flag = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        val base = item.colorArgb ?: style.color.toArgb()
        val word = item.kind == TextKind.CAPTION && item.hiStart >= 0 && item.hiEnd in (item.hiStart + 1)..item.text.length
        if (word) {
            // others: smaller and lighter; the spoken word: bigger and in the highlight colour
            val dim = (base and 0x00FFFFFF) or (0xB0 shl 24)
            fun seg(a: Int, b: Int, color: Int, size: Float) {
                if (b <= a) return
                s.setSpan(ForegroundColorSpan(color), a, b, flag)
                s.setSpan(AbsoluteSizeSpan((px * size).toInt()), a, b, flag)
            }
            seg(0, item.hiStart, dim, 0.85f)
            seg(item.hiStart, item.hiEnd, style.hi.toArgb(), 1.25f)
            seg(item.hiEnd, s.length, dim, 0.85f)
        } else {
            s.setSpan(ForegroundColorSpan(base), 0, s.length, flag)
            s.setSpan(AbsoluteSizeSpan(px.toInt()), 0, s.length, flag)
        }
        s.setSpan(TypefaceSpan(fontSpecs[item.fontIndex.coerceIn(0, fontSpecs.lastIndex)].android), 0, s.length, flag)
        val face = when {
            style.bold && style.italic -> android.graphics.Typeface.BOLD_ITALIC
            style.bold -> android.graphics.Typeface.BOLD
            style.italic -> android.graphics.Typeface.ITALIC
            else -> android.graphics.Typeface.NORMAL
        }
        s.setSpan(StyleSpan(face), 0, s.length, flag)
        if (item.center) s.setSpan(android.text.style.AlignmentSpan.Standard(android.text.Layout.Alignment.ALIGN_CENTER), 0, s.length, flag)
        style.bg?.let { s.setSpan(BackgroundColorSpan(it.toArgb()), 0, s.length, flag) }
        return s
    }
}

/** All captions in one overlay: draws only the caption that is on screen now (the pictures come from CaptionRenderer). */
private class CaptionTrackOverlay(items: List<TextItem>, private val short: Int) : BitmapOverlay() {
    private val items = items.sortedBy { it.startMs }
    private val empty = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
    private val noSettings = StaticOverlaySettings.Builder().build()
    private fun active(us: Long): TextItem? { val ms = us / 1000; return items.firstOrNull { ms >= it.startMs && ms < it.endMs } }

    override fun getBitmap(presentationTimeUs: Long): android.graphics.Bitmap {
        val it = active(presentationTimeUs) ?: return empty
        return CaptionRenderer.render(it, it.sizeFrac * short, (short * 0.94f).toInt())
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val it = active(presentationTimeUs) ?: return noSettings
        return StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(it.x * 2f - 1f, 1f - 2f * it.y).setOverlayFrameAnchor(0f, 0f)
            .setRotationDegrees(-it.rotation).build()
    }
}


/**
 * Compatibility mode for a video layer: its picture is read from the file frame by frame (15 per second) and
 * drawn like a picture overlay. Position, size, turn, fades, keyframes and animations come from [OverlayClip.lookAt].
 */
internal class VideoFrameOverlay(
    context: android.content.Context,
    private val o: OverlayClip,
    private val w: Int,
    private val h: Int,
    private val grow: Float = 1f,                 // the picture is read with at most 2048 points; a layer that is wider is drawn this much bigger
    private val frame: Size = Size(w, h)
) : BitmapOverlay(), BlendSource {
    override val mode: Int get() = o.blend
    override val chroma: OverlayFx? = if (o.chroma) overlayFxFor(o, withMask = false) else null
    override fun frame(presentationTimeUs: Long): android.graphics.Bitmap? = getBitmap(presentationTimeUs)
    override fun place(presentationTimeUs: Long): BlendPlace? {
        if (presentationTimeUs < startUs || presentationTimeUs >= endUs) return null
        val l = o.lookAt(presentationTimeUs / 1000L)
        return BlendPlace(l.x, l.y, grow * l.scale / o.scale.coerceAtLeast(0.01f), l.rotation, l.opacity)
    }
    private val retriever = android.media.MediaMetadataRetriever().apply { runCatching { setDataSource(context, o.uri) } }
    private val blank = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
    private val startUs = o.timelineStartMs * 1000L
    private val endUs = o.timelineEndMs * 1000L
    private val hidden = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    private var cache: android.graphics.Bitmap? = null
    private var cacheIdx = Long.MIN_VALUE
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)

    override fun getBitmap(presentationTimeUs: Long): android.graphics.Bitmap {
        if (presentationTimeUs < startUs || presentationTimeUs >= endUs) return blank
        val idx = (presentationTimeUs - startUs) / 66_000L
        cache?.let { if (idx == cacheIdx) return it }
        val srcMs = o.startMs + (idx * 66L * o.speed).toLong()
        val frame = grab(srcMs.coerceIn(o.startMs, maxOf(o.startMs, o.endMs - 1))) ?: return cache ?: blank
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        if (o.mask != 0) {
            val path = android.graphics.Path()
            val rect = android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat())
            if (o.mask == 1) path.addOval(rect, android.graphics.Path.Direction.CW)
            else { val r = 0.2f * minOf(w, h); path.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW) }
            c.clipPath(path)
        }
        val mx = android.graphics.Matrix().apply {
            postScale(w / frame.width.toFloat(), h / frame.height.toFloat())
            if (o.flipH) postScale(-1f, 1f, w / 2f, h / 2f)
        }
        c.drawBitmap(frame, mx, paint)
        if (frame !== out) frame.recycle()
        cache = out; cacheIdx = idx
        return out
    }

    private fun grab(ms: Long): android.graphics.Bitmap? = runCatching {
        val us = ms * 1000L
        if (android.os.Build.VERSION.SDK_INT >= 27)
            retriever.getScaledFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST, w, h)
        else retriever.getFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
    }.getOrNull()

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        if (presentationTimeUs < startUs || presentationTimeUs >= endUs) return hidden
        val l = o.lookAt(presentationTimeUs / 1000L)
        val k = grow * l.scale / o.scale.coerceAtLeast(0.01f)
        val (ax, ox) = Movie.anchor(l.x * 2f - 1f, w * k / frame.width); val (ay, oy) = Movie.anchor(1f - l.y * 2f, h * k / frame.height)
        return StaticOverlaySettings.Builder()
            .setScale(k, k)
            .setRotationDegrees(-l.rotation)
            .setBackgroundFrameAnchor(ax, ay).setOverlayFrameAnchor(ox, oy)
            .setAlphaScale(l.opacity).build()
    }
}
