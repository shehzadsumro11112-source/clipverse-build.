package com.clipverse.app.core.util

import android.util.Base64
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
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URL
import java.util.concurrent.TimeUnit

/** A problem that can be shown to the person as it is (English text). */
class UploadException(message: String) : Exception(message)

/**
 * Uploads to Bunny Stream exactly like the website:
 * 1) ask our server (/api/bunny-upload) for a one-time upload ticket (the secret key stays on the server),
 * 2) send the file straight to Bunny with the TUS protocol in 1 MB pieces; every piece is retried,
 * 3) ask the server when Bunny has finished converting the video.
 */
object BunnyApi {
    private const val SERVER = "https://clipverse.click/api/bunny-upload"
    private const val CHUNK = 1024 * 1024

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    class Ticket(
        val videoId: String,
        val libraryId: String,
        val expire: Long,
        val signature: String,
        val endpoint: String
    )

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
        val id = json.optString("videoId")
        if (code !in 200..299 || id.isBlank()) {
            val m = json.optString("message").ifBlank { "no answer from the server" }
            throw UploadException("Video server problem ($code): $m")
        }
        Ticket(
            videoId = id,
            libraryId = json.optString("libraryId"),
            expire = json.optLong("expire"),
            signature = json.optString("signature"),
            endpoint = json.optString("endpoint").ifBlank { "https://video.bunnycdn.com/tusupload" }
        )
    }

    /** true = converted and ready, false = still working, throws when Bunny says it failed. */
    suspend fun isReady(videoId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$SERVER?status=$videoId").get().build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use false
                val j = JSONObject(r.body?.string().orEmpty())
                if (j.optBoolean("error")) throw UploadException("The video could not be processed. Please try another video.")
                j.optBoolean("done")
            }
        } catch (e: UploadException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private fun Request.Builder.tus(t: Ticket): Request.Builder = this
        .header("Tus-Resumable", "1.0.0")
        .header("AuthorizationSignature", t.signature)
        .header("AuthorizationExpire", t.expire.toString())
        .header("VideoId", t.videoId)
        .header("LibraryId", t.libraryId)

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP)

    suspend fun tusUpload(
        file: File,
        t: Ticket,
        title: String,
        onProgress: (Int) -> Unit,
        onMessage: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val size = file.length()
        if (size <= 0) throw UploadException("The video file is empty.")

        // 1) create the upload (retry a few times)
        var location: String? = null
        var tries = 0
        while (location == null) {
            currentCoroutineContext().ensureActive()
            try {
                val req = Request.Builder().url(t.endpoint)
                    .post(ByteArray(0).toRequestBody(null))
                    .tus(t)
                    .header("Upload-Length", size.toString())
                    .header("Upload-Metadata", "filetype ${b64("video/mp4")},title ${b64(title)}")
                    .build()
                client.newCall(req).execute().use { r ->
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    val loc = r.header("Location") ?: throw IOException("no location")
                    location = URL(URL(t.endpoint), loc).toString()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tries++
                if (tries > 8) throw UploadException("Upload failed. Please check your internet and try again.")
                onMessage("Weak connection. Retrying...")
                delay(2000L * tries)
            }
        }
        val loc = location!!

        // 2) send the file in 1 MB pieces; a failed piece is retried from the offset the server confirms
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
                    val req = Request.Builder().url(loc)
                        .patch(buf.toRequestBody("application/offset+octet-stream".toMediaType()))
                        .tus(t)
                        .header("Upload-Offset", offset.toString())
                        .build()
                    client.newCall(req).execute().use { r ->
                        if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                        offset = r.header("Upload-Offset")?.toLongOrNull() ?: (offset + len)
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
                    try { // ask the server how much it really has
                        val h = Request.Builder().url(loc).head().tus(t).build()
                        client.newCall(h).execute().use { r ->
                            r.header("Upload-Offset")?.toLongOrNull()?.let { offset = it }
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
