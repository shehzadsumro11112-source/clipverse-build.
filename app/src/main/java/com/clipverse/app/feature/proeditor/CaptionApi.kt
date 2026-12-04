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
 * (https://clipverse.click/api/transcribe, the Gemini key stays on the server) and comes back as timed lines.
 * Needs the person to be logged in. Timeline times are worked out here from each clip's trim and speed.
 */
class ServerCaptionProvider(private val context: Context, private val exporter: ExportManager) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun transcribe(clips: List<Clip>, lang: CaptionLang): List<CaptionLine> = withContext(Dispatchers.IO) {
        val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            ?: throw IllegalStateException("Please log in first")
        val out = ArrayList<CaptionLine>()
        var offset = 0L                                   // where this clip begins on the timeline
        for (c in clips) {
            val lines = transcribeSource(c.uri, lang, token)
            for (l in lines) {
                val s = maxOf(l.startMs, c.startMs); val e = minOf(l.endMs, c.endMs)
                if (e - s < 150L) continue                // outside the trimmed part
                out += CaptionLine(l.text, offset + ((s - c.startMs) / c.speed).toLong(), offset + ((e - c.startMs) / c.speed).toLong())
            }
            offset += c.timelineMs
        }
        out
    }

    private suspend fun transcribeSource(uri: Uri, lang: CaptionLang, token: String): List<CaptionLine> {
        val file = exporter.extractAudio(uri, "captions_tmp_${System.currentTimeMillis()}")
        try {
            val bytes = file.readBytes()
            if (bytes.isEmpty()) throw IllegalStateException("This video has no sound")
            if (bytes.size > 3_200_000) throw IllegalStateException("Video is too long for auto captions (max about 3 minutes per clip)")
            val body = JSONObject()
                .put("audio", Base64.encodeToString(bytes, Base64.NO_WRAP))
                .put("mime", "audio/mp4")
                .put("lang", when (lang) { CaptionLang.URDU -> "ur"; CaptionLang.ROMAN_URDU -> "roman"; CaptionLang.ENGLISH -> "en" })
                .toString()
            // clipverse.click can be blocked on some networks, so the vercel.app address is tried first, then the main one
            var lastError: java.io.IOException? = null
            var response: okhttp3.Response? = null
            var notFound = false
            for (base in listOf("https://clipverse-pwa-v7.vercel.app", "https://clipverse.click")) {
                val req = Request.Builder().url("$base/api/transcribe")
                    .header("Authorization", "Bearer $token")
                    .post(body.toRequestBody("application/json".toMediaType())).build()
                try {
                    val resp = client.newCall(req).execute()
                    if (resp.code == 404 && base.contains("vercel.app")) { resp.close(); notFound = true; continue }
                    response = resp
                    break
                } catch (e: java.io.IOException) {
                    lastError = e
                }
            }
            if (response == null && notFound) throw IllegalStateException("Captions are not set up on the server yet (api/transcribe not found). Deploy the website again.")
            val finalResponse = response ?: throw (lastError ?: java.io.IOException("Server not reachable"))
            finalResponse.use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val msg = runCatching { JSONObject(text).optString("error") }.getOrDefault("")
                    throw IllegalStateException(msg.ifBlank { "Server error ${r.code}" })
                }
                val arr: JSONArray = JSONObject(text).optJSONArray("lines") ?: JSONArray()
                return (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val t = o.optString("text").trim()
                    if (t.isEmpty()) null else CaptionLine(t, (o.optDouble("start", 0.0) * 1000).toLong(), (o.optDouble("end", 0.0) * 1000).toLong())
                }
            }
        } finally {
            file.delete()
        }
    }
}
