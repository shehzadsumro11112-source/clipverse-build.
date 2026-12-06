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
 * Uploads to Mux. The Mux keys stay on our server (Vercel, /api/mux-upload); the app only gets a one-time upload link:
 * 1) createTicket -> server makes a Mux direct upload and returns its link,
 * 2) upload -> the app sends the file straight to Mux (retried a few times),
 * 3) status -> server tells when Mux has converted the video and gives the playback id.
 */
object MuxApi {
    // clipverse.click is sometimes unreachable on some mobile networks; the same server also answers on its vercel.app name
    private val SERVERS = listOf("https://clipverse.click/api/mux-upload", "https://clipverse-pwa-v7.vercel.app/api/mux-upload")

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    class Ticket(val uploadId: String, val url: String)
    class Status(val done: Boolean, val playbackId: String)

    suspend fun createTicket(idToken: String, title: String): Ticket = withContext(Dispatchers.IO) {
        val body = JSONObject().put("idToken", idToken).put("title", title).toString()
            .toRequestBody("application/json".toMediaType())
        var answer: Pair<Int, String>? = null
        for (server in SERVERS) {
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
        val id = json.optString("uploadId")
        val url = json.optString("url")
        if (code !in 200..299 || id.isBlank() || url.isBlank()) {
            val m = json.optString("message").ifBlank { "no answer from the server" }
            throw UploadException("Video server problem ($code): $m")
        }
        Ticket(id, url)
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
                    val req = Request.Builder().url(t.url).put(ProgressBody(file, onProgress)).build()
                    client.newCall(req).execute().use { r ->
                        if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    }
                    onProgress(100)
                    return@withContext
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    tries++
                    if (tries > 4) throw UploadException("Upload failed. Please check your internet and try again.")
                    onMessage("Weak connection. Retrying...")
                    onProgress(0)
                    delay(3000L * tries)
                }
            }
        }

    /** done = converted and the mp4 file is ready; throws when Mux says it failed. */
    suspend fun status(uploadId: String): Status = withContext(Dispatchers.IO) {
        for (server in SERVERS) {
            try {
                val req = Request.Builder().url("$server?status=$uploadId").get().build()
                return@withContext client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use Status(false, "")
                    val j = JSONObject(r.body?.string().orEmpty())
                    if (j.optBoolean("error")) throw UploadException("The video could not be processed. Please try another video.")
                    Status(j.optBoolean("done"), j.optString("playbackId"))
                }
            } catch (e: UploadException) {
                throw e
            } catch (e: Exception) {
                // try the next address
            }
        }
        Status(false, "")
    }
}
