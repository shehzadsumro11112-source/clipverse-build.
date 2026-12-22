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
    /** why the last link failed (error name, HTTP status, host) - shown on the failed page so a problem can be reported */
    val failedInfo = mutableStateMapOf<Int, String>()

    private val candidates = arrayOfNulls<List<String>>(size)
    private val attempt = IntArray(size)
    private val boundId = arrayOfNulls<String>(size)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    /** A link that neither plays nor fails within 10 s (slow / blocked network) is given up for the next link. */
    private fun watchStall(slot: Int) {
        val id = boundId[slot]; val tried = attempt[slot]
        handler.postDelayed({
            if (boundId[slot] == id && attempt[slot] == tried && players[slot].playbackState != Player.STATE_READY) {
                advance(slot, null)
            }
        }, 10_000L)
    }

    val players: List<ExoPlayer> = List(size) { slot ->
        com.clipverse.app.core.util.PlayerFactory.build(context).apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) = onError(slot, error)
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
                watchStall(slot)
                boundPage[slot] = page
                boundId[slot] = items[page].id
            }
            p.volume = com.clipverse.app.core.util.CopyrightMute.volume(items[page])
            if (page == current && play) p.playWhenReady = true
        }
    }

    private fun describe(slot: Int, e: PlaybackException): String {
        var t: Throwable? = e
        var http = ""
        while (t != null) {
            if (t is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) { http = " HTTP ${t.responseCode}"; break }
            t = t.cause
        }
        val url = candidates[slot]?.getOrNull(attempt[slot]).orEmpty()
        val host = url.substringAfter("://").substringBefore("/")
        return "${e.errorCodeName}$http $host"
    }

    private fun onError(slot: Int, error: PlaybackException) {
        val page0 = boundPage[slot]
        if (page0 >= 0) failedInfo[page0] = describe(slot, error)
        advance(slot, error)
    }

    private fun advance(slot: Int, error: PlaybackException?) {
        val c = candidates[slot] ?: return
        val next = attempt[slot] + 1
        if (next < c.size) {
            attempt[slot] = next
            val p = players[slot]
            p.setMediaItem(MediaItem.fromUri(c[next]))
            p.prepare()
            watchStall(slot)
        } else {
            val page = boundPage[slot]
            if (page >= 0) {
                if (error == null) failedInfo[page] = "TIMEOUT ${c.last().substringAfter("://").substringBefore("/")}"
                failed[page] = true
            }
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        players.forEach { it.release() }
    }
}
