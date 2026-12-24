package com.clipverse.app.feature.glam

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.PI
import kotlin.math.sin

/** Changes only the sound of a finished recording. The picture is copied as it is, so it stays sharp and it is quick. */
@UnstableApi
object VoiceFx {
    fun processors(style: VoiceStyle): List<AudioProcessor> = when (style) {
        VoiceStyle.DEEP -> listOf(SonicAudioProcessor().apply { setPitch(.77f) })
        VoiceStyle.HIGH -> listOf(SonicAudioProcessor().apply { setPitch(1.36f) })
        VoiceStyle.ROBOT -> listOf(SonicAudioProcessor().apply { setPitch(.92f) }, RobotVoice())
        else -> emptyList()
    }

    /** The new file next to [input]. Throws when it does not work: the caller must never go on with the real voice by itself. */
    suspend fun apply(ctx: Context, input: File, style: VoiceStyle, onProgress: (Int) -> Unit = {}): File {
        if (style == VoiceStyle.ORIGINAL) return input
        val out = File(input.parentFile, input.nameWithoutExtension + "_v.mp4"); out.delete()
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val main = Handler(Looper.getMainLooper())
                val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(input)))
                    .setRemoveAudio(style == VoiceStyle.MUTE)
                    .setEffects(Effects(processors(style), emptyList())).build()
                val t = Transformer.Builder(ctx).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { main.removeCallbacksAndMessages(null); if (cont.isActive) cont.resume(Unit) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { main.removeCallbacksAndMessages(null); if (cont.isActive) cont.resumeWithException(exportException) }
                }).build()
                t.start(item, out.path)
                val holder = ProgressHolder()
                val tick = object : Runnable { override fun run() { if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress); main.postDelayed(this, 250) } }
                main.post(tick)
                cont.invokeOnCancellation { main.removeCallbacksAndMessages(null); main.post { t.cancel() } }
            }
        }
        if (out.length() <= 0) throw IllegalStateException("empty file")
        return out
    }
}

/** A metallic voice: the loudness buzzes 58 times a second, with a very short echo. */
@UnstableApi
class RobotVoice : BaseAudioProcessor() {
    private var t = 0L; private var line = ShortArray(0); private var at = 0
    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(f)
        return f
    }
    override fun queueInput(input: ByteBuffer) {
        val n = input.remaining(); if (n == 0) return
        val ch = inputAudioFormat.channelCount; val rate = inputAudioFormat.sampleRate
        val need = (rate * 11 / 1000) * ch; if (line.size != need) { line = ShortArray(need); at = 0 }
        val out = replaceOutputBuffer(n)
        while (input.remaining() >= 2 * ch) {
            val buzz = .58f + .42f * sin(2.0 * PI * 58.0 * t / rate).toFloat(); t++
            repeat(ch) {
                val x = input.short.toFloat(); val y = x * buzz + line[at] * .52f
                val v = y.coerceIn(-32768f, 32767f).toInt().toShort(); line[at] = v; at = (at + 1) % line.size
                out.putShort((v * .86f).toInt().toShort())
            }
        }
        input.position(input.limit()); out.flip()
    }
    override fun onFlush() { line.fill(0); at = 0; t = 0 }
    override fun onReset() { line = ShortArray(0); at = 0; t = 0 }
}
