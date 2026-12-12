package com.clipverse.app.core.util

import android.content.Context
import android.media.MediaPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The user's own ElevenLabs API key. It is typed in Settings and kept ONLY on this phone: in a file inside noBackupFilesDir
 * (Android does not put that folder in cloud backups). It is never written in the code, never logged and never sent anywhere
 * except to api.elevenlabs.io in the xi-api-key header.
 */
object ElevenLabsKey {
    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "elevenlabs.key")

    fun get(ctx: Context): String? = try {
        file(ctx).takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) { null }

    /** Saves [key] (trimmed). An empty key removes it. Returns false when the file could not be written. */
    fun set(ctx: Context, key: String): Boolean {
        val k = key.trim()
        if (k.isEmpty()) { clear(ctx); return true }
        return try { file(ctx).writeText(k); true } catch (_: Exception) { false }
    }

    fun clear(ctx: Context) { try { file(ctx).delete() } catch (_: Exception) {} }
}

/** Text to speech through ElevenLabs (POST /v1/text-to-speech/{voice_id}, mp3 back). */
object ElevenLabsApi {
    // ElevenLabs voice ids. Liam is a current default voice; Rachel and Adam are "legacy" voices that ElevenLabs keeps available.
    const val VOICE_RACHEL = "21m00Tcm4TlvDq8ikWAM"
    const val VOICE_ADAM = "pNInz6obpgDQGcFmaJgB"
    const val VOICE_LIAM = "TX3LPaxmHKxFdv7VOQHJ"

    const val TEST_TEXT = "Hi, Hello, Welcome to ClipVerse"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    /** English and Hindi: Multilingual v2 (stable, 10 000 characters). Urdu is not in v2, so Urdu uses Eleven v3. */
    fun modelFor(localeTag: String): String = if (localeTag.startsWith("ur")) "eleven_v3" else "eleven_multilingual_v2"

    /** Speaks [text] with [voiceId] into the mp3 file [out]. Returns null when it worked, else a short error text. */
    suspend fun speak(apiKey: String, voiceId: String, text: String, localeTag: String, out: File): String? = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().put("text", text).put("model_id", modelFor(localeTag)).toString()
            val req = Request.Builder()
                .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=mp3_44100_128")
                .header("xi-api-key", apiKey.trim())
                .header("Accept", "audio/mpeg")
                .post(json.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext explain(r.code, r.body?.string())
                val body = r.body ?: return@withContext "ElevenLabs sent no sound."
                out.parentFile?.mkdirs()
                body.byteStream().use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                if (out.length() < 500L) { out.delete(); "ElevenLabs sent an empty sound." } else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            "No connection to ElevenLabs. Check the internet."
        } catch (e: Exception) {
            "The ElevenLabs request failed."
        }
    }

    private fun explain(code: Int, body: String?): String {
        // ElevenLabs answers {"detail": {"status": "...", "message": "..."}} (or "detail" as a plain text)
        val raw = try {
            when (val d = JSONObject(body ?: "").opt("detail")) {
                is JSONObject -> d.optString("message")
                is String -> d
                else -> ""
            }
        } catch (_: Exception) { "" }
        val msg = raw.trim().take(200)
        if (msg.isNotEmpty()) return "ElevenLabs says: $msg"
        return when (code) {
            401 -> "ElevenLabs does not accept this key (wrong key, no Text to Speech permission, or no credits left)."
            402 -> "ElevenLabs: this voice needs a paid plan."
            429 -> "ElevenLabs: too many requests at once, or your credits are finished."
            else -> "ElevenLabs error $code."
        }
    }
}

/** Plays one sound file (used for the "Test Voice" button and the voice-card preview). */
class ClipPlayer {
    private var mp: MediaPlayer? = null

    fun play(file: File, onDone: () -> Unit = {}, onError: () -> Unit = {}) {
        stop()
        try {
            val p = MediaPlayer()
            mp = p
            p.setDataSource(file.absolutePath)
            p.setOnPreparedListener { it.start() }
            p.setOnCompletionListener { stop(); onDone() }
            p.setOnErrorListener { _, _, _ -> stop(); onError(); true }
            p.prepareAsync()
        } catch (e: Exception) {
            stop(); onError()
        }
    }

    fun stop() {
        val p = mp
        mp = null
        if (p != null) {
            try { p.stop() } catch (_: Exception) {}
            try { p.release() } catch (_: Exception) {}
        }
    }
}
