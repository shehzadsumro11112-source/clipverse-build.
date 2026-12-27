@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.shorts

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color as C
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.clipverse.app.R
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.util.CopyrightMute
import com.clipverse.app.core.util.Gallery
import com.clipverse.app.core.util.VideoUrls
import com.clipverse.app.data.model.ShortVideo
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * "Save video": a video goes into the gallery with the ClipVerse logo, the name of the person who made it and a short last card.
 * It goes on while the person watches the next videos. Own videos can also be saved without the logo.
 */
object VideoSaver {
    sealed interface State {
        data object None : State
        data class Busy(val percent: Int) : State
        data class Done(val uri: Uri) : State
        data class Failed(val text: String, val again: ShortVideo, val logo: Boolean) : State
    }

    private val now = MutableStateFlow<State>(State.None)
    val state: StateFlow<State> = now
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    /** Own videos always; those of others when they are for everybody and their maker did not switch it off. */
    fun allowed(v: ShortVideo, me: String? = ServiceLocator.auth.user.value?.uid): Boolean = (v.uid.isNotBlank() && v.uid == me) || (v.isPublic && !v.noSave)

    fun start(ctx: Context, v: ShortVideo, logo: Boolean = true): Boolean {
        if (now.value is State.Busy || !allowed(v)) return false
        val app = ctx.applicationContext; now.value = State.Busy(0)
        job = scope.launch {
            val dir = File(app.cacheDir, "saver")
            try {
                withContext(Dispatchers.IO) { dir.deleteRecursively(); dir.mkdirs() }
                val src = File(dir, "in.mp4"); val out = File(dir, "out.mp4")
                val silent = CopyrightMute.silent(v); val work = logo || silent
                fetch(VideoUrls.forSaving(v.url), src) { now.value = State.Busy((it * if (work) .45f else .95f).toInt()) }
                if (work) stamp(app, src, out, if (logo) v.user else null, silent) { now.value = State.Busy(45 + (it * .53f).toInt()) }
                val uri = Gallery.saveVideo(app, if (work) out else src, "ClipVerse_${System.currentTimeMillis()}.mp4")
                now.value = State.Done(uri)
            } catch (e: CancellationException) { now.value = State.None; throw e } catch (e: Exception) {
                android.util.Log.w("VideoSaver", e)
                now.value = State.Failed(
                    when (e) { is NoVideo -> "This video could not be loaded."; is ExportException -> "Your phone could not make this video."; is IOException -> if ("ENOSPC" in e.message.orEmpty()) "There is not enough free space on your phone." else "Check your internet and try again."; else -> "The video could not be saved." }, v, logo
                )
            } finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { if (now.value !is State.Done || android.os.Build.VERSION.SDK_INT >= 29) dir.deleteRecursively() } }
        }
        return true
    }

    fun cancel() { job?.cancel(); now.value = State.None }
    fun close() { if (now.value !is State.Busy) now.value = State.None }

    fun shareIntent(uri: Uri): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, uri); clipData = android.content.ClipData.newRawUri("", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share")

    private class NoVideo : IOException("no video")

    /** Loads the file, goes on after a break, and takes the next link when one does not work. */
    internal suspend fun fetch(links: List<String>, to: File, onProgress: (Int) -> Unit): Unit = withContext(Dispatchers.IO) {
        var last: IOException? = null
        for (link in links) {
            to.delete(); var bad = 0
            while (true) {
                currentCoroutineContext().ensureActive(); val have = to.length(); var c: HttpURLConnection? = null
                try {
                    c = URL(link).openConnection() as HttpURLConnection; c.connectTimeout = 15_000; c.readTimeout = 25_000; c.setRequestProperty("Referer", "https://clipverse.click/"); if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                    val code = c.responseCode; if (code !in 200..299) { last = NoVideo(); break }
                    val on = code == 206; val all = c.contentLengthLong.let { if (it > 0) it + (if (on) have else 0L) else -1L }; var got = if (on) have else 0L; var said = -1
                    java.io.FileOutputStream(to, on).use { o ->
                        val b = ByteArray(64 * 1024)
                        c.inputStream.use { s -> while (true) { currentCoroutineContext().ensureActive(); val n = s.read(b); if (n < 0) break; o.write(b, 0, n); got += n; if (all > 0) { val p = (got * 100 / all).toInt(); if (p != said) { said = p; onProgress(p) } } } }
                    }
                    if (all > 0 && got < all) throw IOException("cut"); if (got < 1000) { last = NoVideo(); break }
                    return@withContext
                } catch (e: IOException) { last = e; if (++bad > 2) break; delay(900L * bad) } finally { c?.disconnect() }
            }
        }
        throw last ?: NoVideo()
    }

    /** [name] = null: no logo (only the sound is taken out) */
    internal suspend fun stamp(ctx: Context, src: File, out: File, name: String?, silent: Boolean, onProgress: (Int) -> Unit) {
        val m = MediaMetadataRetriever(); val w: Int; val h: Int; val ms: Long
        try {
            withContext(Dispatchers.IO) { m.setDataSource(src.path) }
            fun n(k: Int) = m.extractMetadata(k)?.toIntOrNull() ?: 0
            val turned = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0; val a = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val b = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (a <= 0 || b <= 0) throw NoVideo(); val (x, y) = size(if (turned) b else a, if (turned) a else b); w = x; h = y
            ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally { runCatching { m.release() } }
        val png = File(out.parentFile, "end.png"); val mark = name?.let { mark(ctx, it, w) }
        if (name != null) withContext(Dispatchers.IO) { val e = endCard(ctx, name, w, h); png.outputStream().use { e.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Unit> { cont ->
                val main = Handler(Looper.getMainLooper()); val fit: Effect = Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
                val fx = ArrayList<Effect>(); fx += fit; if (mark != null) fx += OverlayEffect(ImmutableList.of<androidx.media3.effect.TextureOverlay>(Mark(mark, ms * 500)))
                val items = mutableListOf(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src))).setEffects(Effects(emptyList(), fx)).setRemoveAudio(silent).build())
                if (name != null) items += EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(png)).setImageDurationMs(END_MS).build()).setFrameRate(30).setEffects(Effects(emptyList(), listOf(fit))).build()
                val seq = EditedMediaItemSequence.Builder(*items.toTypedArray()).apply { if (!silent) experimentalSetForceAudioTrack(true) }.build()
                val t = Transformer.Builder(ctx).setMaxDelayBetweenMuxerSamplesMs(120_000L).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setAssetLoaderFactory(DefaultAssetLoaderFactory(ctx, DefaultDecoderFactory.Builder(ctx).setEnableDecoderFallback(true).build(), androidx.media3.common.util.Clock.DEFAULT, null))
                    .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate((w * h * 4.2f).toInt().coerceIn(1_800_000, 5_500_000)).build()).build())
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) { main.removeCallbacksAndMessages(null); if (cont.isActive) cont.resume(Unit) }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { main.removeCallbacksAndMessages(null); if (cont.isActive) cont.resumeWithException(exportException) }
                    }).build()
                t.start(Composition.Builder(listOf(seq)).build(), out.path); val holder = ProgressHolder()
                val tick = object : Runnable { override fun run() { if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress); main.postDelayed(this, 250) } }
                main.post(tick); cont.invokeOnCancellation { main.removeCallbacksAndMessages(null); main.post { t.cancel() } }
            }
        }
        if (out.length() <= 0) throw IllegalStateException("empty video")
    }

    /** the short side is 540 to 720 dots, both sides even */
    internal fun size(a: Int, b: Int): Pair<Int, Int> { val s = minOf(a, b).coerceIn(540, 720).toFloat() / minOf(a, b); return ((a * s + .5f) / 2).toInt() * 2 to ((b * s + .5f) / 2).toInt() * 2 }

    /** in the first half at the top left, then at the bottom right: it cannot be cut off without losing the picture */
    private class Mark(private val b: Bitmap, private val halfUs: Long) : BitmapOverlay() {
        private val one = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(-.93f, .90f).setOverlayFrameAnchor(-1f, 1f).setAlphaScale(.92f).build()
        private val two = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(.93f, -.84f).setOverlayFrameAnchor(1f, -1f).setAlphaScale(.92f).build()
        override fun getBitmap(presentationTimeUs: Long): Bitmap = b
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = if (presentationTimeUs < halfUs) one else two
    }

    private const val END_MS = 1600L
    private fun ink(size: Float, col: Int, bold: Boolean, shade: Float = 0f) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = col; typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL); if (shade > 0) setShadowLayer(shade, 0f, shade / 3, 0xCC000000.toInt()) }
    private fun icon(ctx: Context, at: Float, top: Float, size: Float): Paint? = BitmapFactory.decodeResource(ctx.resources, R.drawable.cv_logo)?.let { b ->
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(size / b.width, size / b.height); postTranslate(at, top) }) } }
    }
    fun cleanName(name: String) = "@" + name.trim().removePrefix("@").replace(Regex("\\s+"), " ").ifBlank { "ClipVerse" }

    /** logo, "ClipVerse" and the name of the person who made the video */
    internal fun mark(ctx: Context, name: String, w: Int): Bitmap {
        val u = w / 720f; val big = ink(34 * u, C.WHITE, true, 6 * u); val small = ink(25 * u, C.WHITE, false, 6 * u); val who = TextUtils.ellipsize(cleanName(name), small, 330 * u, TextUtils.TruncateAt.END).toString()
        val left = 72 * u; val b = Bitmap.createBitmap((left + maxOf(big.measureText("ClipVerse"), small.measureText(who)) + 14 * u).toInt(), (76 * u).toInt(), Bitmap.Config.ARGB_8888); val c = Canvas(b)
        icon(ctx, 6 * u, 10 * u, 54 * u)?.let { c.drawRoundRect(6 * u, 10 * u, 60 * u, 64 * u, 15 * u, 15 * u, it) }
        c.drawText("ClipVerse", left, 36 * u, big); c.drawText(who, left, 65 * u, small); return b
    }

    /** the last card: where the video comes from and how to get the app */
    internal fun endCard(ctx: Context, name: String, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val u = minOf(w / 720f, h / 900f); val mx = w / 2f; val my = h / 2f
        c.drawColor(0xFF0B0614.toInt()); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = RadialGradient(mx, my - 120 * u, maxOf(w, h) * .62f, intArrayOf(0xFF5A1F9E.toInt(), 0xFF220C3F.toInt(), 0xFF0B0614.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP) })
        val s = 190 * u; val top = my - 330 * u
        icon(ctx, mx - s / 2, top, s)?.let { c.drawRoundRect(mx - s / 2, top, mx + s / 2, top + s, 44 * u, 44 * u, it) }
        fun line(t: String, y: Float, p: TextPaint) { p.textAlign = Paint.Align.CENTER; c.drawText(TextUtils.ellipsize(t, p, w * .86f, TextUtils.TruncateAt.END).toString(), mx, y, p) }
        line("ClipVerse", my - 60 * u, ink(72 * u, C.WHITE, true)); line(cleanName(name), my + 14 * u, ink(44 * u, 0xFFF3C9F0.toInt(), true)); line("More videos and your own ones", my + 84 * u, ink(32 * u, 0xFFD5C9EA.toInt(), false))
        val t = ink(38 * u, C.WHITE, true); val say = "Free on Google Play"; val tw = t.measureText(say); val pw = tw + 150 * u; val y = my + 150 * u; val x = mx - pw / 2
        c.drawRoundRect(x, y, x + pw, y + 96 * u, 48 * u, 48 * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(x, 0f, x + pw, 0f, 0xFFD13FC8.toInt(), 0xFF8B3DF0.toInt(), Shader.TileMode.CLAMP) })
        c.drawPath(Path().apply { moveTo(x + 46 * u, y + 30 * u); lineTo(x + 46 * u, y + 66 * u); lineTo(x + 77 * u, y + 48 * u); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.WHITE; style = Paint.Style.FILL_AND_STROKE; strokeWidth = 6 * u; strokeJoin = Paint.Join.ROUND })
        c.drawText(say, x + 100 * u, y + 61 * u, t); return b
    }
}
