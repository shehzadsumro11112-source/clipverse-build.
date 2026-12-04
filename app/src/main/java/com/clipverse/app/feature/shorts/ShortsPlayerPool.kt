@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.shorts

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.clipverse.app.core.util.VideoUrls
import com.clipverse.app.data.model.ShortVideo

/**
 * Three ExoPlayers shared by all pages (page % 3).
 * The page on screen plays; the previous and next page are prepared (paused) so a swipe starts at once.
 * If a link fails the next link of [VideoUrls.candidates] is tried; when all fail the page is marked failed.
 */
class ShortsPlayerPool(context: Context) {
    private val size = 3

    /** Which page each slot currently holds (-1 = none). Compose reads this to attach the right player. */
    val boundPage = mutableStateListOf(-1, -1, -1)
    val buffering = mutableStateListOf(false, false, false)
    val portrait = mutableStateListOf(true, true, true)
    val failed = mutableStateMapOf<Int, Boolean>()

    private val candidates = arrayOfNulls<List<String>>(size)
    private val attempt = IntArray(size)
    private val boundId = arrayOfNulls<String>(size)

    val players: List<ExoPlayer> = List(size) { slot ->
        com.clipverse.app.core.util.PlayerFactory.build(context).apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) = onError(slot)
                override fun onPlaybackStateChanged(playbackState: Int) {
                    buffering[slot] = playbackState == Player.STATE_BUFFERING
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0) portrait[slot] = videoSize.height >= videoSize.width
                }
            })
        }
    }

    fun playerFor(page: Int): ExoPlayer = players[page % size]

    /** Make [current] play (if [play]) and keep its two neighbours prepared. */
    fun sync(current: Int, items: List<ShortVideo>, play: Boolean) {
        players.forEach { it.playWhenReady = false }
        for (page in (current - 1)..(current + 1)) {
            if (page !in items.indices) continue
            val slot = page % size
            val p = players[slot]
            if (boundPage[slot] != page || boundId[slot] != items[page].id) {
                val c = VideoUrls.candidates(items[page].url)
                candidates[slot] = c
                attempt[slot] = 0
                failed.remove(page)
                p.stop()
                p.clearMediaItems()
                p.setMediaItem(MediaItem.fromUri(c[0]))
                p.prepare()
                boundPage[slot] = page
                boundId[slot] = items[page].id
            }
            if (page == current && play) p.playWhenReady = true
        }
    }

    private fun onError(slot: Int) {
        val c = candidates[slot] ?: return
        val next = attempt[slot] + 1
        if (next < c.size) {
            attempt[slot] = next
            val p = players[slot]
            p.setMediaItem(MediaItem.fromUri(c[next]))
            p.prepare()
        } else {
            val page = boundPage[slot]
            if (page >= 0) failed[page] = true
        }
    }

    fun release() {
        players.forEach { it.release() }
    }
}
