package com.clipverse.app.feature.sounds

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * Plays the chosen song while the camera films, so people can sing or dance to it. The video itself gets the clean file afterwards:
 * [begun] = where the song was when the first picture was taken, from there it goes on in the video.
 */
class SoundTape(ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val p = ExoPlayer.Builder(ctx.applicationContext).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
        addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) go() }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended = true; if (state == Player.STATE_READY) length = duration.coerceAtLeast(0) }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { failed = true; go() }
        })
    }
    private var onGo: (() -> Unit)? = null; private var gone = false                          // after [release] nothing happens any more (the film may still be ending)
    var ended by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var length by mutableLongStateOf(0L)
    private var from = 0L
    var begun = 0L
        private set

    /** how far the song went since the first picture */
    val played: Long get() = if (failed || gone) 0 else p.currentPosition - begun

    /** how long the song still goes on from the chosen place */
    val left: Long get() = if (length <= 0) Long.MAX_VALUE else (length - from).coerceAtLeast(0)

    private fun go() { main.removeCallbacksAndMessages(null); onGo?.let { onGo = null; it() } }

    fun load(f: File, startMs: Long) { from = startMs; begun = startMs; ended = false; failed = false; length = 0; p.setMediaItem(MediaItem.fromUri(Uri.fromFile(f)), startMs); p.prepare(); p.playWhenReady = false }

    /** starts the song from the chosen place; [then] comes when it can be heard (or after a moment, so the camera never waits for ever) */
    fun start(then: () -> Unit) { if (gone) return; ended = false; if (failed) return then(); p.seekTo(from); onGo = then; main.postDelayed({ go() }, 900); p.play() }
    fun play() { if (!gone) p.play() }
    /** the first picture is taken now */
    fun mark() { if (!gone) begun = if (failed) from else p.currentPosition }
    fun pause() { onGo = null; main.removeCallbacksAndMessages(null); if (!gone) p.pause() }
    /** the film has [filmedMs] so far: the song waits exactly there */
    fun waitAt(filmedMs: Long) { if (gone) return; p.pause(); if (!ended) p.seekTo(begun + filmedMs) }
    fun back() { if (gone) return; pause(); ended = false; p.seekTo(from) }
    fun release() { if (gone) return; gone = true; main.removeCallbacksAndMessages(null); onGo = null; p.release() }
}
