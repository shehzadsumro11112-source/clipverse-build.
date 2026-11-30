@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.editor

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlin.math.abs

/**
 * The preview engine of the Editor: the video player (plays only the kept parts, at the chosen speed),
 * plus a music player and a voice-over player that follow the video's position.
 */
class EditorPlayback(ctx: Context) {
    private val appCtx = ctx.applicationContext
    val main: ExoPlayer = ExoPlayer.Builder(appCtx).build()
    private val music: ExoPlayer = ExoPlayer.Builder(appCtx).build()
    private val voice: ExoPlayer = ExoPlayer.Builder(appCtx).build()
    private val recorder = VoiceRecorder(appCtx)

    var playing by mutableStateOf(false)
        private set
    var recording by mutableStateOf(false)
        private set

    private var hasMusic = false
    private var hasVoice = false
    private var loadedVideo: String? = null
    private var loadedMusic: String? = null
    private var loadedVoice: String? = null

    fun loadVideo(path: String, startMs: Long) {
        if (loadedVideo == path) return
        loadedVideo = path
        main.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        main.prepare()
        main.seekTo(startMs)
        main.playWhenReady = false
    }

    fun loadMusic(path: String?) {
        if (loadedMusic == path) return
        loadedMusic = path
        hasMusic = path != null
        if (path == null) {
            music.stop()
            music.clearMediaItems()
        } else {
            music.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
            music.prepare()
            music.playWhenReady = false
        }
    }

    fun loadVoice(path: String?) {
        if (loadedVoice == path) return
        loadedVoice = path
        hasVoice = path != null
        if (path == null) {
            voice.stop()
            voice.clearMediaItems()
        } else {
            voice.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
            voice.prepare()
            voice.playWhenReady = false
        }
    }

    fun applyLevels(p: EditProject) {
        main.volume = if (recording) 0f else p.videoVolume.coerceIn(0f, 1f)
        // ExoPlayer volume is limited to 1.0, so a boost above 100% only exists in the exported video
        music.volume = p.musicVolume.coerceIn(0f, 1f)
        voice.volume = p.voiceVolume.coerceIn(0f, 1f)
        main.playbackParameters = PlaybackParameters(p.speed)
    }

    fun seekSource(ms: Long) {
        main.seekTo(ms)
    }

    fun setPlaying(p: EditProject, on: Boolean) {
        playing = on
        main.playWhenReady = on
        if (on) {
            val out = p.outPosition(main.currentPosition)
            if (hasMusic) {
                music.seekTo(out)
                music.playWhenReady = true
            }
            if (hasVoice && !recording) {
                voice.seekTo(out)
                voice.playWhenReady = true
            }
        } else {
            music.playWhenReady = false
            voice.playWhenReady = false
        }
    }

    /** Called ~25 times a second while the screen is open. Returns true when the end was reached (playback stopped). */
    fun tick(p: EditProject): Boolean {
        if (!playing) return false
        val pos = main.currentPosition
        val segs = p.segments
        val ended = main.playbackState == Player.STATE_ENDED
        val idx = segs.indexOfFirst { pos >= it.startMs && pos < it.endMs }
        if (ended || idx < 0) {
            val next = if (ended) null else segs.firstOrNull { it.startMs > pos }
            if (next != null) {
                main.seekTo(next.startMs)
                return false
            }
            setPlaying(p, false)
            main.seekTo(segs.first().startMs)
            return true
        }
        val out = p.outPosition(pos)
        if (hasMusic && abs(music.currentPosition - out) > 500) music.seekTo(out)
        if (hasVoice && !recording && abs(voice.currentPosition - out) > 500) voice.seekTo(out)
        return false
    }

    val position: Long get() = main.currentPosition

    fun startRecording(p: EditProject): Boolean {
        if (!recorder.start()) return false
        recording = true
        main.volume = 0f
        main.seekTo(p.segments.first().startMs)
        setPlaying(p, true)
        return true
    }

    /** Stops the recording. Returns the voice file (or null when nothing usable was recorded). */
    fun stopRecording(p: EditProject): File? {
        val f = recorder.stop()
        recording = false
        setPlaying(p, false)
        main.volume = p.videoVolume.coerceIn(0f, 1f)
        return f
    }

    fun release() {
        recorder.stopQuiet()
        main.release()
        music.release()
        voice.release()
    }
}
