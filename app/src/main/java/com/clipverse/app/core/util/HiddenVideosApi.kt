package com.clipverse.app.core.util

import com.clipverse.app.data.model.ShortVideo
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Your own videos that ClipVerse's copyright check hid. Nobody else sees them: they come from ClipVerse's server
 * (signed in as you), not from the public videos list.
 */
object HiddenVideosApi {
    private const val URL = "https://account.clipverse.duckdns.org/videos/hidden"
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    data class Hidden(val video: ShortVideo, val reason: String)

    suspend fun load(): List<Hidden> {
        val user = FirebaseAuth.getInstance().currentUser ?: return emptyList()
        return try {
            val token = user.getIdToken(false).await().token ?: return emptyList()
            withContext(Dispatchers.IO) {
                val req = Request.Builder().url(URL).header("Authorization", "Bearer $token").build()
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@withContext emptyList()
                    val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("videos") ?: return@withContext emptyList()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val url = o.optString("url")
                        if (url.isBlank()) return@mapNotNull null
                        Hidden(
                            ShortVideo(
                                id = o.optString("id"), url = url, caption = o.optString("caption"), title = o.optString("title"),
                                user = o.optString("user"), uid = o.optString("uid"), views = 0, likedBy = emptyList(),
                                comments = emptyList(), soundBy = "", createdAt = o.optLong("createdAt"),
                                type = o.optString("type").ifBlank { "short" }, duration = o.optInt("duration"), thumbAt = o.optInt("thumbAt")
                            ),
                            o.optString("reason")
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }
}
