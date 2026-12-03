@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import kotlin.math.abs

/**
 * Plays the whole project in the preview.
 *  - every Clip becomes one MediaItem (trimmed with ClippingConfiguration) in an ExoPlayer playlist
 *  - speed / volume are applied per clip when playback moves to it
 *  - music runs in a second ExoPlayer that is kept in sync
 *
 * positionMs is TIMELINE time (what the playhead shows), not source-file time.
 */
class PreviewController(context: Context) {

    val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        setSeekParameters(SeekParameters.EXACT)
    }
    private val audioPlayer: ExoPlayer = ExoPlayer.Builder(context).build()
    private val voicePlayer: ExoPlayer = ExoPlayer.Builder(context).build()
    private var hasVoice = false

    private var clips: List<Clip> = emptyList()
    private var totalMs = 0L
    private var hasAudio = false

    var positionMs by mutableLongStateOf(0L); private set
    var isPlaying by mutableStateOf(false); private set
    /** false until the player has drawn a real frame; the UI shows a poster image meanwhile */
    var hasFrame by mutableStateOf(false); private set

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                this@PreviewController.isPlaying = isPlaying
                syncAudio()
            }

            override fun onRenderedFirstFrame() { hasFrame = true }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = applyClipParams()

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    player.pause(); audioPlayer.pause(); voicePlayer.pause(); positionMs = totalMs
                }
            }
        })
    }

    /** Rebuilds the playlist after any edit (split, trim, delete...). Keeps the playhead where it was. */
    fun setClips(newClips: List<Clip>) {
        val resume = positionMs
        clips = newClips
        totalMs = newClips.sumOf { it.timelineMs }
        if (newClips.isEmpty()) {
            player.clearMediaItems(); positionMs = 0; return
        }
        player.setMediaItems(newClips.map { c ->
            MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()
            ).build()
        })
        hasFrame = false
        player.playWhenReady = false
        player.prepare()
        seekToGlobal(resume.coerceAtMost((totalMs - 1).coerceAtLeast(0)))
    }

    fun setAudio(a: AudioItem?) {
        hasAudio = a != null
        if (a == null) { audioPlayer.clearMediaItems(); return }
        audioPlayer.setMediaItem(MediaItem.fromUri(a.uri))
        audioPlayer.volume = a.volume
        audioPlayer.prepare()
        audioPlayer.seekTo(positionMs)
        syncAudio()
    }

    fun setVoice(a: AudioItem?) {
        hasVoice = a != null
        if (a == null) { voicePlayer.clearMediaItems(); return }
        voicePlayer.setMediaItem(MediaItem.fromUri(a.uri))
        voicePlayer.volume = a.volume
        voicePlayer.prepare()
        voicePlayer.seekTo(positionMs)
        syncAudio()
    }

    fun setEffects(effects: List<Effect>) = player.setVideoEffects(effects)

    fun togglePlay() {
        if (player.isPlaying) player.pause()
        else {
            if (positionMs >= totalMs - 50) seekToGlobal(0)
            player.play()
        }
    }

    fun pause() = player.pause()

    /** Move the playhead to a timeline position. */
    fun seekToGlobal(ms: Long) {
        if (clips.isEmpty()) return
        val target = ms.coerceIn(0, totalMs)
        var acc = 0L
        for ((i, c) in clips.withIndex()) {
            if (target < acc + c.timelineMs || i == clips.lastIndex) {
                val within = ((target - acc) * c.speed).toLong()
                    .coerceIn(0, (c.endMs - c.startMs - 1).coerceAtLeast(0))
                player.seekTo(i, within)
                applyClipParams(i)
                positionMs = target
                if (hasAudio) audioPlayer.seekTo(target)
                if (hasVoice) voicePlayer.seekTo(target)
                return
            }
            acc += c.timelineMs
        }
    }

    /** Call ~30x per second from the UI. */
    fun refreshPosition() {
        if (player.playbackState == Player.STATE_ENDED) return
        val p = globalPosition()
        positionMs = p
        if (isPlaying && hasAudio && abs(audioPlayer.currentPosition - p) > 400) audioPlayer.seekTo(p)
        if (isPlaying && hasVoice && abs(voicePlayer.currentPosition - p) > 400) voicePlayer.seekTo(p)
    }

    fun release() {
        ThumbnailStore.release()
        player.release(); audioPlayer.release(); voicePlayer.release()
    }

    // ---------------------------------------------------------------- internals

    private fun globalPosition(): Long {
        if (clips.isEmpty()) return 0
        val idx = player.currentMediaItemIndex.coerceIn(0, clips.lastIndex)
        val before = clips.take(idx).sumOf { it.timelineMs }
        return before + (player.currentPosition.coerceAtLeast(0) / clips[idx].speed).toLong()
    }

    private fun applyClipParams(index: Int = player.currentMediaItemIndex) {
        val c = clips.getOrNull(index) ?: return
        player.playbackParameters = PlaybackParameters(c.speed)
        player.volume = c.volume.coerceIn(0f, 1f)
    }

    private fun syncAudio() {
        val playing = player.isPlaying
        if (hasAudio) {
            if (playing) { audioPlayer.seekTo(globalPosition()); audioPlayer.play() } else audioPlayer.pause()
        }
        if (hasVoice) {
            if (playing) { voicePlayer.seekTo(globalPosition()); voicePlayer.play() } else voicePlayer.pause()
        }
    }
}
