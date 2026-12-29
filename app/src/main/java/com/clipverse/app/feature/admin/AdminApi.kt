package com.clipverse.app.feature.admin

import com.clipverse.app.data.model.ShortVideo
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** A video that nobody sees any more, and why. [byAdmin] = taken away in the Admin Panel, else by the copyright check. */
data class GoneVideo(val video: ShortVideo, val reason: String, val byAdmin: Boolean, val at: Long)

/**
 * The Admin Panel's steps on ClipVerse's own server: take a video away and put it back. The server lets only admin accounts in, keeps
 * everything of the video, and tells the uploader in the bell.
 */
object AdminApi {
    internal var base = "https://account.clipverse.duckdns.org/admin"        // a test puts its own server here
    private val client = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    /** the call itself: path, body (null = only ask) -> number and text of the answer (a test puts its own here) */
    internal var call: suspend (String, JSONObject?) -> Pair<Int, String> = { path, body ->
        val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token ?: throw IllegalStateException("Log in first.")
        withContext(Dispatchers.IO) {
            val r = Request.Builder().url(base + path).header("Authorization", "Bearer $token")
            if (body != null) r.post(body.toString().toRequestBody("application/json".toMediaType()))
            client.newCall(r.build()).execute().use { it.code to it.body?.string().orEmpty() }
        }
    }

    suspend fun remove(id: String, owner: String, reason: String): Result<Unit> = go("/remove", JSONObject().put("id", id).put("owner", owner).put("reason", reason)) { }
    suspend fun restore(id: String): Result<Unit> = go("/restore", JSONObject().put("id", id)) { }
    suspend fun removed(): Result<List<GoneVideo>> = go("/removed", null) { o ->
        val a = o.optJSONArray("videos"); (0 until (a?.length() ?: 0)).mapNotNull { i -> a?.optJSONObject(i)?.let(::gone) }
    }

    internal fun gone(o: JSONObject): GoneVideo? {
        val id = o.optString("id"); if (id.isBlank()) return null
        return GoneVideo(
            ShortVideo(
                id = id, url = o.optString("url"), caption = o.optString("caption"), title = o.optString("title"), user = o.optString("user"), uid = o.optString("uid"),
                views = o.optLong("views"), likedBy = emptyList(), comments = emptyList(), soundBy = "", createdAt = o.optLong("createdAt"),
                type = o.optString("type").ifBlank { "short" }, duration = o.optInt("duration"), thumbAt = o.optInt("thumbAt")
            ), o.optString("reason"), o.optString("by") == "admin", o.optLong("at")
        )
    }

    private suspend fun <T> go(path: String, body: JSONObject?, read: (JSONObject) -> T): Result<T> = try {
        val (code, text) = call(path, body); val o = runCatching { JSONObject(text) }.getOrNull()
        when {
            code in 200..299 && o != null -> Result.success(read(o))
            // a server from before version 5.10.0 does not know this address
            code == 404 && o?.optString("error") == "not_found" -> fail("The ClipVerse server does not know this yet. Update the server first.")
            else -> fail(o?.optString("message")?.ifBlank { null } ?: "The server did not answer ($code). Try again.")
        }
    } catch (e: CancellationException) { throw e } catch (e: IllegalStateException) { fail(e.message ?: "Log in first.") } catch (e: Exception) { fail("Check your internet and try again.") }

    private fun <T> fail(words: String): Result<T> = Result.failure(IllegalStateException(words))
}
