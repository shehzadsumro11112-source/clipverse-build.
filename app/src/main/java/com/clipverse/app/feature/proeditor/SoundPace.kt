@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.graphics.Matrix
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import java.nio.ByteBuffer

/**
 * Keeps the picture of a film near its sound when the two are read apart. A recorded screen on which little moves has few pictures, so they are made much faster than the sound.
 * Every finished picture then waits for its sound in the memory of the video encoder: after some minutes that was 3 GB (Android 14, 2 January 2027) and the phone stopped the app.
 * [heard] = the parts of the project that have sound of their own.
 */
internal class SoundPace(private val heard: List<LongRange>) {
    @Volatile private var soundMs = 0L

    /** Is the picture so far ahead that it should slow down? */
    internal fun ahead(pictureMs: Long): Boolean = pictureMs - soundMs > LEAD_MS && heard.any { pictureMs in it && soundMs < it.last && soundMs >= it.first - LEAD_MS }

    /** Goes at the end of the sound of a clip that begins at [startMs] of the project. Changes nothing. */
    fun meter(startMs: Long): AudioProcessor = object : BaseAudioProcessor() {
        private var frames = 0L
        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
            frames = 0L; return inputAudioFormat
        }
        override fun queueInput(inputBuffer: ByteBuffer) {
            val n = inputBuffer.remaining(); if (n == 0) return
            replaceOutputBuffer(n).put(inputBuffer).flip()
            frames += n / inputAudioFormat.bytesPerFrame; soundMs = startMs + frames * 1000L / inputAudioFormat.sampleRate
        }
        override fun onReset() { frames = 0L }
    }

    /** Changes no picture: it only waits a moment (never for long, so nothing can stand still because of it). */
    fun brake(): MatrixTransformation {
        val same = Matrix()
        return MatrixTransformation { us -> if (ahead(us / 1000L)) try { Thread.sleep(WAIT_MS) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }; same }
    }

    private companion object { const val LEAD_MS = 15_000L; const val WAIT_MS = 250L }
}
