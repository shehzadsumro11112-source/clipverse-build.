package com.clipverse.app.feature.proeditor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class GifItem(val id: String, val thumb: String, val gif: String)

/** GIF search through our server (https://clipverse.click/api/gifs): the GIF service key stays on the server. */
object GifApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    private val hosts = listOf("https://clipverse.click", "https://clipverse-pwa-v7.vercel.app")

    suspend fun search(query: String): List<GifItem> = withContext(Dispatchers.IO) {
        var last: Exception = IllegalStateException("GIF search failed")
        // clipverse.click is sometimes unreachable on some mobile networks (connection reset): then the same server is tried by its vercel.app name
        for (h in hosts) {
            val url = "$h/api/gifs".toHttpUrlOrNull()!!.newBuilder().addQueryParameter("q", query.trim()).build()
            try {
                return@withContext client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (!r.isSuccessful) throw IllegalStateException(runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty().ifBlank { "GIF search failed (${r.code})" })
                    val arr = JSONObject(text).optJSONArray("items") ?: return@use emptyList<GifItem>()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        GifItem(o.optString("id"), o.optString("thumb"), o.optString("gif")).takeIf { it.thumb.isNotBlank() && it.gif.isNotBlank() }
                    }
                }
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        throw last
    }

    suspend fun download(url: String, out: File): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@use false
                r.body!!.byteStream().use { i -> out.outputStream().use { i.copyTo(it) } }
                true
            }
        }.getOrDefault(false)
    }
}
