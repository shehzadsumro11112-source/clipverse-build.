@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Export-side equalizer: a bass shelf (120 Hz) and a treble shelf (6 kHz), PCM 16-bit, any channel count. */
class EqProcessor(private val bassDb: Float, private val trebleDb: Float) : BaseAudioProcessor() {

    private class Biquad(var b0: Double, var b1: Double, var b2: Double, var a1: Double, var a2: Double) {
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        fun run(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    private var low: Array<Biquad> = emptyArray()
    private var high: Array<Biquad> = emptyArray()

    /** RBJ shelving filter. [highShelf] false = low shelf. */
    private fun shelf(rate: Int, freq: Double, gainDb: Double, highShelf: Boolean): Biquad {
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2.0 * PI * freq / rate
        val cw = cos(w); val sw = sin(w)
        val alpha = sw / 2.0 * sqrt(2.0)           // shelf slope 1
        val tsa = 2.0 * sqrt(a) * alpha
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        if (!highShelf) {
            b0 = a * ((a + 1) - (a - 1) * cw + tsa); b1 = 2 * a * ((a - 1) - (a + 1) * cw); b2 = a * ((a + 1) - (a - 1) * cw - tsa)
            a0 = (a + 1) + (a - 1) * cw + tsa; a1 = -2 * ((a - 1) + (a + 1) * cw); a2 = (a + 1) + (a - 1) * cw - tsa
        } else {
            b0 = a * ((a + 1) + (a - 1) * cw + tsa); b1 = -2 * a * ((a - 1) + (a + 1) * cw); b2 = a * ((a + 1) + (a - 1) * cw - tsa)
            a0 = (a + 1) - (a - 1) * cw + tsa; a1 = 2 * ((a - 1) - (a + 1) * cw); a2 = (a + 1) - (a - 1) * cw - tsa
        }
        return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        val rate = inputAudioFormat.sampleRate
        low = Array(ch) { shelf(rate, 120.0, bassDb.toDouble(), false) }
        high = Array(ch) { shelf(rate, 6000.0, trebleDb.toDouble(), true) }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        val out = replaceOutputBuffer(remaining)
        val frames = remaining / (2 * ch)
        for (f in 0 until frames) {
            for (c in 0 until ch) {
                var x = inputBuffer.getShort().toDouble()
                x = low[c].run(x)
                x = high[c].run(x)
                out.putShort(x.toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }

    override fun onReset() {
        low.forEach { it.x1 = 0.0; it.x2 = 0.0; it.y1 = 0.0; it.y2 = 0.0 }
        high.forEach { it.x1 = 0.0; it.x2 = 0.0; it.y1 = 0.0; it.y2 = 0.0 }
    }
}
