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
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await

/**
 * AI voices (ElevenLabs) through the ClipVerse server: POST /api/tts. The ElevenLabs key is ONLY in the Vercel environment
 * (ELEVENLABS_API_KEY); the app has no key. The server needs a login, gives each user 500 characters a day and logs every request.
 */
object ElevenLabsApi {
    // ElevenLabs voice ids of the cards (Dream = Rachel, Adam, Liam). The app sends only the card name; the server knows the ids.
    const val VOICE_RACHEL = "21m00Tcm4TlvDq8ikWAM"
    const val VOICE_ADAM = "pNInz6obpgDQGcFmaJgB"
    const val VOICE_LIAM = "TX3LPaxmHKxFdv7VOQHJ"

    private val HOSTS = listOf("https://clipverse.click", "https://clipverse-pwa-v7.vercel.app")

    sealed class Result {
        data class Ok(val remaining: Int) : Result()
        object Limit : Result()                       // "Daily limit reached"
        object NoLogin : Result()
        data class Fail(val message: String) : Result()
    }

    private fun voiceName(voiceId: String) = when (voiceId) { VOICE_ADAM -> "adam"; VOICE_LIAM -> "liam"; else -> "dream" }

    /** Language sent to the server (it picks the ElevenLabs model: Urdu needs eleven_v3). */
    fun modelFor(localeTag: String): String = if (localeTag.startsWith("ur")) "v3" else "v2"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    private suspend fun token(force: Boolean): String? {
        val u = FirebaseAuth.getInstance().currentUser ?: return null
        return try { u.getIdToken(force).await().token } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** One POST to /api/tts (clipverse.click, then the vercel.app name if that host cannot be reached). */
    private fun post(json: JSONObject, tok: String): okhttp3.Response {
        val body = json.toString().toRequestBody("application/json".toMediaType())
        var last: IOException? = null
        for (h in HOSTS) {
            try {
                return client.newCall(Request.Builder().url("$h/api/tts").header("Authorization", "Bearer $tok").post(body).build()).execute()
            } catch (e: IOException) { last = e }
        }
        throw last ?: IOException("no server")
    }

    private suspend fun request(json: JSONObject, out: File?): Result = withContext(Dispatchers.IO) {
        try {
            var tok = token(false) ?: return@withContext Result.NoLogin
            var r = post(json, tok)
            if (r.code == 401) {                                   // an old login token: get a fresh one once
                r.close()
                tok = token(true) ?: return@withContext Result.NoLogin
                r = post(json, tok)
            }
            r.use { resp ->
                if (resp.code == 401) return@withContext Result.NoLogin
                if (resp.code == 429) return@withContext Result.Limit
                if (!resp.isSuccessful) {
                    val msg = try { JSONObject(resp.body?.string().orEmpty()).optString("error") } catch (_: Exception) { "" }
                    return@withContext Result.Fail(msg.ifBlank { "Voice server error ${resp.code}" })
                }
                val remaining = resp.header("X-TTS-Remaining")?.toIntOrNull() ?: -1
                if (out == null) {
                    val j = try { JSONObject(resp.body?.string().orEmpty()) } catch (_: Exception) { JSONObject() }
                    return@withContext Result.Ok(j.optInt("remaining", -1))
                }
                val b = resp.body ?: return@withContext Result.Fail("The server sent no sound.")
                out.parentFile?.mkdirs()
                b.byteStream().use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                if (out.length() < 500L) { out.delete(); Result.Fail("The server sent an empty sound.") } else Result.Ok(remaining)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Result.Fail("No connection to the voice server. Check the internet.")
        } catch (e: Exception) {
            Result.Fail("The voice request failed.")
        }
    }

    /** [text] spoken by the card voice [voiceId] into the mp3 [out]; counts against today's 500 characters. */
    suspend fun speak(voiceId: String, text: String, localeTag: String, out: File): Result =
        request(JSONObject().put("text", text).put("voice", voiceName(voiceId)).put("lang", localeTag), out)

    /** A short fixed sample of the voice (card preview); the server picks the text and does not count it. */
    suspend fun sample(voiceId: String, localeTag: String, out: File): Result =
        request(JSONObject().put("sample", true).put("voice", voiceName(voiceId)).put("lang", localeTag), out)

    /** Characters left today (null = not logged in / server not reachable). */
    suspend fun remaining(): Int? = when (val r = request(JSONObject().put("check", true), null)) {
        is Result.Ok -> r.remaining.takeIf { it >= 0 }
        else -> null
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
