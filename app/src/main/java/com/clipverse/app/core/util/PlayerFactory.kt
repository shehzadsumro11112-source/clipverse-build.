@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.core.util

import android.content.Context
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * ExoPlayer for the feed / watch videos. It sends the same Referer as the website (clipverse.click), so the video
 * host (Bunny hotlink protection) accepts the request, and it follows http <-> https redirects (Cloudinary / Oracle links).
 * Videos go through [VideoCache]: played (or pre-downloaded) parts come from the phone. Playback starts as soon as
 * about half a second is ready (TikTok-like quick start).
 */
object PlayerFactory {
    fun build(context: Context): ExoPlayer {
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_500,
                /* maxBufferMs = */ 30_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500
            )
            .build()
        return ExoPlayer.Builder(context.applicationContext)
            .setLoadControl(load)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context.applicationContext).setDataSourceFactory(VideoCache.factory(context)))
            .build()
    }
}
