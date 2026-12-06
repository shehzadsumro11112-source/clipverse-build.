@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Export-side noise reduction (PCM 16-bit): removes low rumble (high-pass ~90 Hz) and a noise gate that learns the
 * background level and turns it down while nobody is speaking. Works on any channel count.
 */
class NoiseReduceProcessor : BaseAudioProcessor() {
    private var hpPrevIn = FloatArray(2)
    private var hpPrevOut = FloatArray(2)
    private var env = 0f
    private var floor = 0.01f
    private var gain = 1f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        hpPrevIn = FloatArray(inputAudioFormat.channelCount.coerceAtLeast(1))
        hpPrevOut = FloatArray(inputAudioFormat.channelCount.coerceAtLeast(1))
        env = 0f; floor = 0.01f; gain = 1f
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        val rate = inputAudioFormat.sampleRate.toFloat()
        val out = replaceOutputBuffer(remaining)
        val frames = remaining / (2 * ch)
        val hpA = 1f - (2f * Math.PI.toFloat() * 90f / rate)            // one-pole high-pass
        val attack = 1f - kotlin.math.exp(-1f / (0.005f * rate))        // 5 ms
        val release = 1f - kotlin.math.exp(-1f / (0.12f * rate))        // 120 ms
        val gainUp = 1f - kotlin.math.exp(-1f / (0.015f * rate))        // opens in 15 ms
        val gainDown = 1f - kotlin.math.exp(-1f / (0.08f * rate))       // closes in 80 ms
        val floorRise = 1f - kotlin.math.exp(-1f / (6f * rate))         // the noise floor may rise slowly
        val tmp = FloatArray(ch)
        for (f in 0 until frames) {
            var peak = 0f
            for (c in 0 until ch) {
                val x = inputBuffer.getShort() / 32768f
                val y = hpA * (hpPrevOut[c] + x - hpPrevIn[c])
                hpPrevIn[c] = x; hpPrevOut[c] = y
                tmp[c] = y
                if (abs(y) > peak) peak = abs(y)
            }
            env += (peak - env) * (if (peak > env) attack else release)
            // the floor follows the quietest level quickly and the louder levels only very slowly
            floor = if (env < floor) env.coerceAtLeast(0.0008f) else floor + (env - floor) * floorRise
            val open = env > floor * 2.2f + 0.004f
            val target = if (open) 1f else 0.12f
            gain += (target - gain) * (if (target > gain) gainUp else gainDown)
            for (c in 0 until ch) out.putShort((tmp[c] * gain * 32768f).toInt().coerceIn(-32768, 32767).toShort())
        }
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }

    override fun onReset() {
        env = 0f; floor = 0.01f; gain = 1f
        hpPrevIn.fill(0f); hpPrevOut.fill(0f)
    }
}
