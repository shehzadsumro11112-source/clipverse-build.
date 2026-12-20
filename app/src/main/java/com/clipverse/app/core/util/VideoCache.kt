@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.core.util

import android.content.Context
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.concurrent.Executors

/**
 * Video cache on the phone (like TikTok): a video that was played, or whose start was downloaded ahead, plays again
 * from the phone without loading. Up to [MAX_BYTES]; the oldest videos are removed first. Settings > Clear cache empties it.
 */
object VideoCache {
    private const val MAX_BYTES = 400L * 1024 * 1024
    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "video_cache"),
            LeastRecentlyUsedCacheEvictor(MAX_BYTES),
            StandaloneDatabaseProvider(context.applicationContext)
        ).also { cache = it }
    }

    fun http(): DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
        .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 ClipVerseApp")
        .setDefaultRequestProperties(mapOf("Referer" to "https://clipverse.click/", "Origin" to "https://clipverse.click"))

    /** Reads from the phone first, then the internet (and keeps what it downloads). */
    fun factory(context: Context): CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(get(context))
        .setUpstreamDataSourceFactory(http())
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** Empties the video cache (Settings > Clear cache). Must not be called while a video plays. */
    fun clear(context: Context) {
        runCatching {
            val c = get(context)
            c.keys.toList().forEach { c.removeResource(it) }
        }
    }

    fun sizeBytes(context: Context): Long = runCatching { get(context).cacheSpace }.getOrDefault(0L)
}

/**
 * Downloads the START of the next videos in the background (first [AHEAD_BYTES] of each), so a swipe starts playing
 * at once. One video at a time, newest request first; nothing is downloaded twice.
 */
object VideoPrefetch {
    private const val AHEAD_BYTES = 1_500_000L
    private val worker = Executors.newSingleThreadExecutor()
    private val done = java.util.Collections.synchronizedSet(HashSet<String>())

    fun ahead(context: Context, urls: List<String>) {
        val app = context.applicationContext
        for (u in urls) {
            val link = VideoUrls.candidates(u).firstOrNull() ?: continue
            if (!done.add(link)) continue
            worker.execute {
                runCatching {
                    val ds = VideoCache.factory(app).createDataSource()
                    CacheWriter(ds, DataSpec.Builder().setUri(Uri.parse(link)).setLength(AHEAD_BYTES).build(), null, null).cache()
                }.onFailure { done.remove(link) }
            }
        }
    }
}
