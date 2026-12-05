@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Export-side audio fade (PCM 16-bit, any channel count).
 * Fade in over the first [fadeInMs] of the item, fade out over the last [fadeOutMs] of [itemLengthMs].
 * Position is counted in sample frames from the start of the item, so it needs no timestamps.
 * With both fades 0 it is never added (see ExportManager.fadeProcessorOrNull), so nothing changes then.
 */
class AudioFadeProcessor(
    private val fadeInMs: Long,
    private val fadeOutMs: Long,
    private val itemLengthMs: Long
) : BaseAudioProcessor() {

    private var frameIndex = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        frameIndex = 0L
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val rate = inputAudioFormat.sampleRate.toDouble()
        val out = replaceOutputBuffer(remaining)
        val framesInBuffer = remaining / (2 * channels)
        val fadeInFrames = fadeInMs * rate / 1000.0
        val fadeOutFrames = fadeOutMs * rate / 1000.0
        val totalFrames = itemLengthMs * rate / 1000.0
        for (f in 0 until framesInBuffer) {
            val pos = (frameIndex + f).toDouble()
            var gain = 1.0
            if (fadeInFrames > 0) gain = minOf(gain, pos / fadeInFrames)
            if (fadeOutFrames > 0) gain = minOf(gain, (totalFrames - pos) / fadeOutFrames)
            val g = gain.coerceIn(0.0, 1.0)
            for (c in 0 until channels) {
                val s = inputBuffer.getShort().toInt()
                out.putShort((s * g).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        frameIndex += framesInBuffer
        // a trailing partial frame (should not happen) is copied unchanged
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }

    override fun onReset() {
        frameIndex = 0L
    }
}
