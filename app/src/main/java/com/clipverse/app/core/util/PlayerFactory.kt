@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.core.util

import android.content.Context
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * ExoPlayer for the feed / watch videos. It sends the same Referer as the website (clipverse.click), so the video
 * host (Bunny hotlink protection) accepts the request, and it follows http <-> https redirects (Cloudinary / Oracle links).
 */
object PlayerFactory {
    fun build(context: Context): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 ClipVerseApp")
            .setDefaultRequestProperties(mapOf("Referer" to "https://clipverse.click/", "Origin" to "https://clipverse.click"))
        return ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context.applicationContext).setDataSourceFactory(http))
            .build()
    }
}
