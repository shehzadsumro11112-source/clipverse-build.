package com.clipverse.app.core.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Uploads to Cloudflare R2. The R2 keys stay on our server (Vercel, /api/r2-upload); the app only gets a one-time upload link:
 * 1) createTicket -> server checks the login and returns a 15-minute upload link + the public link of the file,
 * 2) upload -> the app sends the file straight to R2 (retried a few times).
 * R2 does not convert videos, so there is no waiting step: the video is ready as soon as the upload ends.
 */
object R2Api {
    private const val SERVER = "https://clipverse.click/api/r2-upload"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    class Ticket(val uploadUrl: String, val publicUrl: String)

    suspend fun createTicket(idToken: String, size: Long = 0L): Ticket = withContext(Dispatchers.IO) {
        val body = JSONObject().put("idToken", idToken).put("size", size).toString().toRequestBody("application/json".toMediaType())
        // clipverse.click is sometimes unreachable on some mobile networks; the same server also answers on its vercel.app name
        var answer: Pair<Int, String>? = null
        for (server in listOf(SERVER, "https://clipverse-pwa-v7.vercel.app/api/r2-upload")) {
            try {
                val req = Request.Builder().url(server).post(body).build()
                answer = client.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
                break
            } catch (e: IOException) {
                // try the next address
            }
        }
        val (code, text) = answer
            ?: throw UploadException("Could not reach the ClipVerse server. Please check your internet and try again.")
        val json = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
        val up = json.optString("uploadUrl")
        val pub = json.optString("publicUrl")
        if (code !in 200..299 || up.isBlank() || pub.isBlank()) {
            val m = json.optString("message").ifBlank { "no answer from the server" }
            throw UploadException("Video server problem ($code): $m")
        }
        Ticket(up, pub)
    }

    private class ProgressBody(val file: File, val onProgress: (Int) -> Unit) : RequestBody() {
        override fun contentType() = "video/mp4".toMediaType()
        override fun contentLength() = file.length()
        override fun writeTo(sink: BufferedSink) {
            val total = file.length().coerceAtLeast(1)
            var sent = 0L
            file.source().use { src ->
                val buf = okio.Buffer()
                while (true) {
                    val n = src.read(buf, 256 * 1024L)
                    if (n <= 0) break
                    sink.write(buf, n)
                    sent += n
                    onProgress(minOf(99, (sent * 100 / total).toInt()))
                }
            }
        }
    }

    suspend fun upload(file: File, t: Ticket, onProgress: (Int) -> Unit, onMessage: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            if (file.length() <= 0) throw UploadException("The video file is empty.")
            var tries = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                try {
                    val req = Request.Builder().url(t.uploadUrl).put(ProgressBody(file, onProgress)).build()
                    client.newCall(req).execute().use { r ->
                        if (r.code !in 200..299) {
                            val r2body = r.body?.string().orEmpty().take(3000)
                            val code = Regex("<Code>([^<]+)</Code>").find(r2body)?.groupValues?.get(1).orEmpty()
                            val why = Regex("<Message>([^<]+)</Message>").find(r2body)?.groupValues?.get(1).orEmpty()
                            throw IOException("HTTP ${r.code} $code $why".trim())
                        }
                    }
                    onProgress(100)
                    return@withContext
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    tries++
                    val lastWhy = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(200)
                    if (tries > 4) throw UploadException("Upload failed. Please check your internet and try again. ($lastWhy)")
                    onMessage("Weak connection. Retrying $tries/4... ($lastWhy)")
                    onProgress(0)
                    delay(3000L * tries)
                }
            }
        }
}
