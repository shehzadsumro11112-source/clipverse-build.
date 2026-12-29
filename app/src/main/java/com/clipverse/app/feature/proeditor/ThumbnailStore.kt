package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One shared, fast thumbnail source for the timeline and the preview poster.
 *  - one MediaMetadataRetriever per video (kept open, so each frame costs milliseconds, not 100s of ms)
 *  - decoding runs on Dispatchers.IO, one frame at a time per video
 *  - one shared LruCache, so scrolling back never decodes the same frame again
 *  - frames are rounded to 500 ms so neighbouring thumbnails share work
 */
object ThumbnailStore {
    private const val STEP_MS = 500L
    private const val SIZE = 160

    private val cache = object : LruCache<String, Bitmap>(80) {}
    private val retrievers = HashMap<String, MediaMetadataRetriever>()
    private val locks = HashMap<String, Mutex>()

    @Synchronized private fun lockFor(key: String) = locks.getOrPut(key) { Mutex() }

    fun peek(uri: Uri, ms: Long): Bitmap? = cache.get(key(uri, ms))

    private fun key(uri: Uri, ms: Long) = "$uri@${(ms / STEP_MS) * STEP_MS}"

    suspend fun frame(context: Context, uri: Uri, ms: Long): Bitmap? {
        val k = key(uri, ms)
        cache.get(k)?.let { return it }
        return withContext(Dispatchers.IO) {
            lockFor(uri.toString()).withLock {
                cache.get(k)?.let { return@withLock it }
                try {
                    val r = synchronized(retrievers) {
                        retrievers.getOrPut(uri.toString()) {
                            MediaMetadataRetriever().apply { setDataSource(context.applicationContext, uri) }
                        }
                    }
                    val t = ((ms / STEP_MS) * STEP_MS) * 1000L
                    val bmp = if (android.os.Build.VERSION.SDK_INT >= 27)
                        r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SIZE, SIZE)
                    else r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    bmp?.also { cache.put(k, it) }
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    /** The exact picture at [ms], big enough for the preview. It is not kept. */
    suspend fun exact(context: Context, uri: Uri, ms: Long): Bitmap? = withContext(Dispatchers.IO) {
        lockFor(uri.toString()).withLock {
            try {
                val r = synchronized(retrievers) {
                    retrievers.getOrPut(uri.toString()) { MediaMetadataRetriever().apply { setDataSource(context.applicationContext, uri) } }
                }
                if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, 640, 640)
                else r.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Free the open retrievers (call when the editor closes). */
    fun release() {
        synchronized(retrievers) {
            retrievers.values.forEach { try { it.release() } catch (_: Exception) {} }
            retrievers.clear()
        }
    }
}
