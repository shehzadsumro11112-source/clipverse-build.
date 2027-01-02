@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.media.ExifInterface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Turns a photo into a normal video clip (silent, 30 fps), so a photo works everywhere a video clip works:
 * trim, speed, filters, overlays on top of it, export. The clip is [SOURCE_MS] long; the editor shows the first
 * [DEFAULT_MS] and the user can drag it longer.
 */
object ImageToVideo {
    const val SOURCE_MS = 20_000L
    const val DEFAULT_MS = 5_000L

    fun isImage(ctx: Context, uri: Uri): Boolean =
        (ctx.contentResolver.getType(uri) ?: "").startsWith("image/")

    /** Upright, even-sized (max 1080 x 1920) copy of the picture as a PNG file. */
    private fun prepare(ctx: Context, uri: Uri): File? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 3000 || bounds.outHeight / sample > 3000) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val turn = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            when (ExifInterface(ins).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (turn != 0f) {
            val m = android.graphics.Matrix().apply { postRotate(turn) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        // fit inside 1080 x 1920 (portrait) or 1920 x 1080 (landscape), never bigger than needed, both sides even
        val longMax = 1920f
        val shortMax = 1080f
        val long = maxOf(bmp.width, bmp.height).toFloat()
        val short = minOf(bmp.width, bmp.height).toFloat()
        val k = minOf(1f, longMax / long, shortMax / short).let { if (it < 1f) it else 1f }
        val w = ((bmp.width * k).toInt() / 2 * 2).coerceAtLeast(2)
        val h = ((bmp.height * k).toInt() / 2 * 2).coerceAtLeast(2)
        if (w != bmp.width || h != bmp.height) bmp = Bitmap.createScaledBitmap(bmp, w, h, true)
        val dir = File(ctx.cacheDir, "imgclips").apply { mkdirs() }
        val f = File(dir, "src_${System.nanoTime()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        f
    }.getOrNull()

    /** Returns the video file's Uri, or null when the picture could not be read or encoded. */
    suspend fun make(ctx: Context, uri: Uri): Uri? {
        val app = ctx.applicationContext
        val png = withContext(Dispatchers.IO) {
            val used = ProjectStore.usedPaths(app)                   // a project may be opened again after a month
            File(app.filesDir, "imgclips").apply { mkdirs() }.listFiles()?.forEach {
                if (it.path !in used && System.currentTimeMillis() - it.lastModified() > 3L * 24 * 3600 * 1000) it.delete()
            }
            prepare(app, uri)
        } ?: return null
        val out = File(File(app.filesDir, "imgclips").apply { mkdirs() }, "photo_${System.currentTimeMillis()}.mp4")
        val ok = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Boolean> { cont ->
                try {
                    val item = EditedMediaItem.Builder(
                        MediaItem.Builder().setUri(Uri.fromFile(png)).setImageDurationMs(SOURCE_MS).build()
                    ).setDurationUs(SOURCE_MS * 1000L).setFrameRate(30).build()
                    // the picture has no sound: ask for a silent audio track so it mixes with normal clips later
                    val seq = EditedMediaItemSequence.Builder(item).experimentalSetForceAudioTrack(true).build()
                    val t = Transformer.Builder(app)
                        .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(c: Composition, r: ExportResult) { if (cont.isActive) cont.resume(true) }
                            override fun onError(c: Composition, r: ExportResult, e: ExportException) { if (cont.isActive) cont.resume(false) }
                        }).build()
                    t.start(Composition.Builder(listOf(seq)).build(), out.absolutePath)
                    cont.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { t.cancel() } }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(false)
                }
            }
        }
        png.delete()
        return if (ok && out.length() > 0) Uri.fromFile(out) else { out.delete(); null }
    }
}
