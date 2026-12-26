package com.clipverse.app.feature.proeditor

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Auto captions: the audio of each clip is pulled out on the phone, sent to our server
 * (https://clipverse.click/api/transcribe, the Whisper key stays on the server) and comes back as timed words (or lines).
 * Needs the person to be logged in. Timeline times are worked out here from each clip's trim and speed.
 */
private class AuthExpired : Exception("The server could not verify your login (401). Please try again; if it stays, the website server file api/transcribe.js must be updated.")

class ServerCaptionProvider(private val context: Context, private val exporter: ExportManager) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun transcribe(clips: List<Clip>, lang: CaptionLang): List<CaptionLine> = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: throw com.clipverse.app.feature.join.JoinDoor.needed()
        // always a fresh login token (a stale one was the cause of "log in again")
        var token = user.getIdToken(true).await().token ?: throw IllegalStateException("Could not get a login token. Please try again.")
        val out = ArrayList<CaptionLine>()
        var offset = 0L                                   // where this clip begins on the timeline
        for (c in clips) {
            val lines = try {
                transcribeSource(c.uri, lang, token)
            } catch (e: AuthExpired) {
                token = user.getIdToken(true).await().token ?: throw IllegalStateException("Could not get a login token. Please try again.")
                transcribeSource(c.uri, lang, token)
            }
            for (l in lines) {
                val s = maxOf(l.startMs, c.startMs); val e = minOf(l.endMs, c.endMs)
                if (e - s < 150L) continue                // outside the trimmed part
                out += CaptionLine(l.text, offset + ((s - c.startMs) / c.speed).toLong(), offset + ((e - c.startMs) / c.speed).toLong(), l.isWord)
            }
            offset += c.timelineMs
        }
        out
    }

    /** Auto lyrics: the words of the music track [a], placed on the timeline where the music plays. */
    suspend fun transcribeAudio(a: AudioItem, totalMs: Long, lang: CaptionLang): List<CaptionLine> = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: throw com.clipverse.app.feature.join.JoinDoor.needed()
        var token = user.getIdToken(true).await().token ?: throw IllegalStateException("Could not get a login token. Please try again.")
        val lines = try { transcribeSource(a.uri, lang, token) } catch (e: AuthExpired) {
            token = user.getIdToken(true).await().token ?: throw IllegalStateException("Could not get a login token. Please try again.")
            transcribeSource(a.uri, lang, token)
        }
        val endSrc = a.inMs + a.barLengthMs(totalMs)
        lines.mapNotNull { l ->
            val s = maxOf(l.startMs, a.inMs); val e = minOf(l.endMs, endSrc)
            if (e - s < 120L) null else l.copy(startMs = a.startMs + s - a.inMs, endMs = a.startMs + e - a.inMs)
        }
    }

    /** Translates caption texts on the server (POST /api/translate, Groq / Gemini keys stay on the server). Same count, same order. */
    suspend fun translate(texts: List<String>, to: String): List<String> = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: throw com.clipverse.app.feature.join.JoinDoor.needed()
        val body = JSONObject().put("texts", JSONArray(texts)).put("to", to).toString()
        fun call(token: String): Pair<Int, String> {
            val reqFor = { host: String -> Request.Builder().url("$host/api/translate").header("Authorization", "Bearer $token")
                .post(body.toRequestBody("application/json".toMediaType())).build() }
            val resp = try { client.newCall(reqFor("https://clipverse.click")).execute() }
                catch (e: java.io.IOException) { client.newCall(reqFor("https://clipverse-pwa-v7.vercel.app")).execute() }
            return resp.use { it.code to (it.body?.string().orEmpty()) }
        }
        var (code, text) = call(user.getIdToken(false).await().token ?: throw IllegalStateException("Please log in first"))
        if (code == 401) { val r = call(user.getIdToken(true).await().token ?: throw IllegalStateException("Please log in first")); code = r.first; text = r.second }
        if (code == 404) throw IllegalStateException("The website must be updated first (V102 with api/translate.js)")
        if (code !in 200..299) {
            val msg = runCatching { JSONObject(text).optString("error") }.getOrDefault("")
            throw IllegalStateException(msg.ifBlank { "Server error $code" })
        }
        val arr = JSONObject(text).optJSONArray("texts") ?: throw IllegalStateException("The server sent nothing")
        if (arr.length() != texts.size) throw IllegalStateException("The translation came back incomplete")
        (0 until arr.length()).map { arr.optString(it).ifBlank { texts[it] } }
    }

    /** A sound file that is already made (Studio mixes its own timeline). Times are inside that file. */
    suspend fun transcribeFile(file: java.io.File, lang: CaptionLang): List<CaptionLine> = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: throw com.clipverse.app.feature.join.JoinDoor.needed()
        var token = user.getIdToken(false).await().token ?: throw IllegalStateException("Could not get a login token. Please try again.")
        try { transcribeBytes(file.readBytes(), lang, token) } catch (e: AuthExpired) {
            token = user.getIdToken(true).await().token ?: throw IllegalStateException("Could not get a login token. Please try again.")
            transcribeBytes(file.readBytes(), lang, token)
        }
    }

    private suspend fun transcribeSource(uri: Uri, lang: CaptionLang, token: String): List<CaptionLine> {
        val file = exporter.extractAudio(uri, "captions_tmp_${System.currentTimeMillis()}")
        try {
            return transcribeBytes(file.readBytes(), lang, token)
        } finally {
            file.delete()
        }
    }

    private fun transcribeBytes(bytes: ByteArray, lang: CaptionLang, token: String): List<CaptionLine> {
            if (bytes.isEmpty()) throw IllegalStateException("This video has no sound")
            if (bytes.size > 3_200_000) throw IllegalStateException("Video is too long for auto captions (max about 3 minutes per clip)")
            val body = JSONObject()
                .put("audio", Base64.encodeToString(bytes, Base64.NO_WRAP))
                .put("mime", "audio/mp4")
                .put("lang", when (lang) { CaptionLang.URDU -> "ur"; CaptionLang.ROMAN_URDU -> "roman"; CaptionLang.ENGLISH -> "en" })
                .toString()
            val reqFor = { host: String -> Request.Builder().url("$host/api/transcribe")
                .header("Authorization", "Bearer $token")
                .post(body.toRequestBody("application/json".toMediaType())).build() }
            // clipverse.click is sometimes unreachable on some mobile networks: the same server answers on vercel.app
            val resp = try { client.newCall(reqFor("https://clipverse.click")).execute() }
                catch (e: java.io.IOException) { client.newCall(reqFor("https://clipverse-pwa-v7.vercel.app")).execute() }
            resp.use { r ->
                val text = r.body?.string().orEmpty()
                if (r.code == 401) throw AuthExpired()
                if (!r.isSuccessful) {
                    val msg = runCatching { JSONObject(text).optString("error") }.getOrDefault("")
                    throw IllegalStateException(msg.ifBlank { "Server error ${r.code}" })
                }
                val root = JSONObject(text)
                val words: JSONArray? = root.optJSONArray("words")
                if (words != null && words.length() > 0) {
                    return (0 until words.length()).mapNotNull { i ->
                        val o = words.optJSONObject(i) ?: return@mapNotNull null
                        val t = o.optString("text").trim()
                        if (t.isEmpty()) null else CaptionLine(t, (o.optDouble("start", 0.0) * 1000).toLong(), (o.optDouble("end", 0.0) * 1000).toLong(), isWord = true)
                    }
                }
                val arr: JSONArray = root.optJSONArray("lines") ?: JSONArray()
                return (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val t = o.optString("text").trim()
                    if (t.isEmpty()) null else CaptionLine(t, (o.optDouble("start", 0.0) * 1000).toLong(), (o.optDouble("end", 0.0) * 1000).toLong())
                }
            }
    }
}
