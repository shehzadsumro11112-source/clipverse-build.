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
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * Uploads to Mux:
 * 1) ask our server (/api/mux-upload) for a one-time upload link (the Mux secret stays on the server),
 * 2) PUT the file straight to Mux in 2 MB pieces (each piece is retried and the upload can resume),
 * 3) ask the server for the playback id and for when Mux has finished preparing the video.
 */
object MuxApi {
    private const val SERVER = "https://clipverse.click/api/mux-upload"
    private const val CHUNK = 8 * 262144 // Mux needs a multiple of 256 KB

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)       // Mux answers 308 "send the next piece": that is not a redirect
        .followSslRedirects(false)
        .build()

    class Ticket(val uploadId: String, val url: String)

    class Status(val playbackId: String, val ready: Boolean)

    suspend fun createTicket(idToken: String, title: String): Ticket = withContext(Dispatchers.IO) {
        val body = JSONObject().put("idToken", idToken).put("title", title).toString()
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url(SERVER).post(body).build()
        val (code, text) = try {
            client.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: IOException) {
            throw UploadException("Could not reach the ClipVerse server. Please check your internet and try again.")
        }
        val json = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
        val id = json.optString("uploadId")
        val url = json.optString("url")
        if (code !in 200..299 || id.isBlank() || url.isBlank()) {
            val m = json.optString("message").ifBlank { "no answer from the server" }
            throw UploadException("Video server problem ($code): $m")
        }
        Ticket(id, url)
    }

    /** Playback id as soon as Mux has made the video from the upload, and whether it is ready to play. Null = not yet. */
    suspend fun status(uploadId: String): Status? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$SERVER?status=$uploadId").get().build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val j = JSONObject(r.body?.string().orEmpty())
                if (j.optBoolean("error")) throw UploadException("The video could not be processed. Please try another video.")
                val pid = j.optString("playbackId")
                if (pid.isBlank()) null else Status(pid, j.optBoolean("done"))
            }
        } catch (e: UploadException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun upload(file: File, t: Ticket, onProgress: (Int) -> Unit, onMessage: (String) -> Unit) = withContext(Dispatchers.IO) {
        val size = file.length()
        if (size <= 0) throw UploadException("The video file is empty.")
        var offset = 0L
        var failures = 0
        RandomAccessFile(file, "r").use { raf ->
            while (offset < size) {
                currentCoroutineContext().ensureActive()
                try {
                    val len = minOf(CHUNK.toLong(), size - offset).toInt()
                    val buf = ByteArray(len)
                    raf.seek(offset)
                    raf.readFully(buf)
                    val end = offset + len - 1
                    val req = Request.Builder().url(t.url)
                        .put(buf.toRequestBody("application/octet-stream".toMediaType()))
                        .header("Content-Range", "bytes $offset-$end/$size")
                        .build()
                    client.newCall(req).execute().use { r ->
                        when {
                            r.code == 308 -> offset = end + 1
                            r.code in 200..299 -> offset = end + 1
                            else -> throw IOException("HTTP ${r.code}")
                        }
                    }
                    failures = 0
                    onProgress(minOf(99, (offset * 100 / size).toInt()))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures++
                    if (failures > 30) throw UploadException("Upload failed. Please check your internet and try again.")
                    onMessage("Weak connection. Continuing...")
                    delay(minOf(3000L * failures, 15000L))
                    // ask Mux how much it really has, then continue from there
                    try {
                        val q = Request.Builder().url(t.url)
                            .put(ByteArray(0).toRequestBody(null))
                            .header("Content-Range", "bytes */$size")
                            .build()
                        client.newCall(q).execute().use { r ->
                            if (r.code == 308) {
                                val got = r.header("Range")?.substringAfter("-")?.trim()?.toLongOrNull()
                                offset = if (got == null) 0L else got + 1
                            }
                        }
                    } catch (e2: Exception) {
                        // try the same piece again
                    }
                }
            }
        }
        onProgress(100)
    }
}
