package com.desk.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Reads text aloud with the phone's own voice (works without internet). Urdu and Hindi text use the
 * Urdu / Hindi voice when the phone has it. Can be paused and goes on from the same sentence.
 */
class ReadAloud(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val main = Handler(Looper.getMainLooper())
    private var parts: List<String> = emptyList()
    private var index = 0
    var speaking = false
        private set
    var paused = false
        private set

    /** called on the main thread: (part now, all parts) or done = true at the end */
    var onProgress: ((Int, Int, Boolean) -> Unit)? = null
    /** a message for the user (e.g. the Urdu voice is missing) */
    var onMessage: ((String) -> Unit)? = null

    fun start(lines: List<String>) {
        parts = split(lines)
        index = 0
        paused = false
        if (parts.isEmpty()) return
        speakFrom(0)
    }

    fun pause() {
        if (!speaking) return
        paused = true
        speaking = false
        tts?.stop()
        onProgress?.invoke(index, parts.size, false)
    }

    fun resume() {
        if (!paused) return
        paused = false
        speakFrom(index)
    }

    fun stop() {
        paused = false
        speaking = false
        parts = emptyList()
        tts?.stop()
    }

    fun setRate(r: Float) {
        tts?.setSpeechRate(r)
        if (speaking) speakFrom(index)
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    private fun speakFrom(from: Int) {
        val engine = tts
        if (engine == null || !ready) {
            if (engine == null) {
                tts = TextToSpeech(context.applicationContext) { status ->
                    main.post {
                        if (status == TextToSpeech.SUCCESS) {
                            ready = true
                            tts?.setOnUtteranceProgressListener(listener)
                            speakFrom(from)
                        } else onMessage?.invoke("Text to speech is not available on this phone")
                    }
                }
            }
            return
        }
        engine.setSpeechRate(Store.speechRate)
        chooseVoice(engine)
        engine.stop()
        speaking = true
        for (i in from until parts.size) {
            engine.speak(parts[i], TextToSpeech.QUEUE_ADD, null, "p$i")
        }
    }

    private var voiceFor = ""

    private fun chooseVoice(engine: TextToSpeech) {
        val sample = parts.take(5).joinToString(" ")
        val lang = when {
            sample.any { it in '؀'..'ۿ' } -> "ur"
            sample.any { it in 'ऀ'..'ॿ' } -> "hi"
            else -> ""
        }
        if (lang == voiceFor) return
        voiceFor = lang
        if (lang.isEmpty()) {
            engine.language = Locale.getDefault()
            return
        }
        val r = engine.setLanguage(Locale(lang, if (lang == "ur") "PK" else "IN"))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            val name = if (lang == "ur") "Urdu" else "Hindi"
            onMessage?.invoke("$name voice is not installed. Add it in phone Settings › Text-to-speech (Google Speech Services).")
        }
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val i = utteranceId?.removePrefix("p")?.toIntOrNull() ?: return
            main.post {
                index = i
                onProgress?.invoke(i, parts.size, false)
            }
        }

        override fun onDone(utteranceId: String?) {
            val i = utteranceId?.removePrefix("p")?.toIntOrNull() ?: return
            main.post {
                if (i >= parts.size - 1 && speaking) {
                    speaking = false
                    index = 0
                    onProgress?.invoke(parts.size, parts.size, true)
                }
            }
        }

        @Deprecated("old phones")
        override fun onError(utteranceId: String?) {
        }
    }

    companion object {
        /** Text to speech takes at most about 4000 letters at a time: long paragraphs are cut at sentence ends. */
        fun split(lines: List<String>, max: Int = 3000): List<String> {
            val out = ArrayList<String>()
            for (raw in lines) {
                var l = raw.trim()
                if (l.isEmpty()) continue
                while (l.length > max) {
                    var cut = -1
                    for (mark in listOf(". ", "۔ ", "? ", "! ", "। ", "; ", ", ", " ")) {
                        val k = l.lastIndexOf(mark, max)
                        if (k > max / 3) { cut = k + mark.length; break }
                    }
                    if (cut <= 0) cut = max
                    out.add(l.substring(0, cut).trim())
                    l = l.substring(cut).trim()
                }
                if (l.isNotEmpty()) out.add(l)
            }
            return out
        }
    }
}
