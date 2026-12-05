package com.clipverse.app.core.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * A picture for videos that have no thumbnail file (the old Oracle videos): one frame taken from the video itself.
 * Kept in memory and in the cache folder, so each frame is fetched only once.
 */
object VideoFrames {
    private val memory = object : LruCache<String, Bitmap>(40) {}
    private val gate = Semaphore(2) // never more than 2 videos opened at once (slow 4G)

    suspend fun thumbnail(ctx: Context, v: com.clipverse.app.data.model.ShortVideo): Bitmap? {
        val key = if (v.thumbAt > 0) v.id + "_" + v.thumbAt else v.id
        memory.get(key)?.let { return it }
        val file = File(File(ctx.cacheDir, "thumbs").apply { mkdirs() }, sha(key) + ".jpg")
        return withContext(Dispatchers.IO) {
            if (file.exists()) {
                BitmapFactory.decodeFile(file.absolutePath)?.let {
                    memory.put(key, it)
                    return@withContext it
                }
            }
            gate.withPermit {
                // try the fast link first, then the others
                for (link in VideoUrls.candidates(v.url)) {
                    val b = grab(link, if (v.thumbAt > 0) v.thumbAt else 1)
                    if (b != null) {
                        memory.put(key, b)
                        try {
                            file.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                        } catch (e: Exception) {
                        }
                        return@withContext b
                    }
                }
                null
            }
        }
    }

    private fun grab(link: String, thumbAtSec: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(link, HashMap<String, String>())
            val at = (if (thumbAtSec > 0) thumbAtSec else 1) * 1_000_000L
            val b = r.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: r.getFrameAtTime(-1)
                ?: return null
            val scale = 480f / maxOf(b.width, b.height)
            if (scale < 1f) Bitmap.createScaledBitmap(b, (b.width * scale).toInt().coerceAtLeast(1), (b.height * scale).toInt().coerceAtLeast(1), true) else b
        } catch (e: Exception) {
            null
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
    }

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
