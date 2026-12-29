package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

/** Original sound effects, calculated on the phone (no downloaded or copied audio). */
object SoundFx {
    val names = listOf("Beep", "Pop", "Whoosh", "Ding", "Boom", "Laser", "Coin", "Alarm", "Heartbeat", "Rise")
    private val seconds = listOf(0.4, 0.35, 0.8, 1.2, 1.0, 0.5, 0.5, 1.2, 1.0, 1.5)
    private const val RATE = 44100

    fun durationMs(i: Int) = (seconds[i] * 1000).toLong()

    /** Writes effect [i] as a mono 16-bit WAV file. */
    fun write(i: Int, out: File) {
        val n = (RATE * seconds[i]).toInt()
        val wav = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        wav.put("data".toByteArray()).putInt(n * 2)
        val noise = Random(7)
        var smooth = 0.0
        for (k in 0 until n) {
            val t = k.toDouble() / RATE
            val p = k.toDouble() / n
            val v = when (i) {
                0 -> sin(2 * PI * 880 * t)
                1 -> sin(2 * PI * (300 * t + 900 * t * t)) * exp(-12 * t)
                2 -> { smooth += (noise.nextDouble() * 2 - 1 - smooth) * (0.02 + 0.3 * sin(PI * p)); smooth * 2 * sin(PI * p) }
                3 -> (sin(2 * PI * 1320 * t) + 0.5 * sin(2 * PI * 2640 * t)) / 1.5 * exp(-4 * t)
                4 -> sin(2 * PI * (90 * t - 25 * t * t)) * exp(-4 * t)
                5 -> sin(2 * PI * (1800 * t - 1500 * t * t)) * (1 - p)
                6 -> sin(2 * PI * (if (t < 0.1) 988.0 else 1319.0) * t) * (1 - p)
                7 -> sin(2 * PI * (if ((t * 5).toInt() % 2 == 0) 800.0 else 1000.0) * t) * 0.7
                8 -> sin(2 * PI * 60 * t) * (exp(-18 * t) + if (t > 0.3) exp(-18 * (t - 0.3)) else 0.0)
                else -> sin(2 * PI * (200 * t + 300 * t * t)) * p
            }
            val edge = minOf(1.0, k / 200.0, (n - k) / 200.0)   // no click at the start or end
            wav.putShort((v.coerceIn(-1.0, 1.0) * edge * 26000).toInt().toShort())
        }
        out.writeBytes(wav.array())
    }
}

@Composable
fun SoundFxDialog(onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    ToolBox(
        scrolls = true,
        onDismissRequest = onDismiss,
        title = { Text("Sound effects") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { SoundFx.names.forEachIndexed { i, name -> TextButton(onClick = { onPick(i) }) { Text(name) } } } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
