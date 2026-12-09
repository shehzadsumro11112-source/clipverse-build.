package com.clipverse.app.feature.proeditor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class StockItem(val id: String, val thumb: String, val url: String, val sec: Int)

/** Stock photos and videos from Pixabay through our server (https://clipverse.click/api/stock): the Pixabay key stays on the server. */
object StockApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    private val hosts = listOf("https://clipverse.click", "https://clipverse-pwa-v7.vercel.app")

    suspend fun search(video: Boolean, query: String): List<StockItem> = withContext(Dispatchers.IO) {
        var last: Exception = IllegalStateException("Stock search failed")
        for (h in hosts) {
            val url = "$h/api/stock".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("type", if (video) "video" else "photo")
                .addQueryParameter("q", query.trim()).build()
            try {
                return@withContext client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (!r.isSuccessful) throw IllegalStateException(runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty().ifBlank { "Stock search failed (${r.code})" })
                    val arr = JSONObject(text).optJSONArray("items") ?: return@use emptyList<StockItem>()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        StockItem(o.optString("id"), o.optString("thumb"), o.optString("url"), o.optInt("sec")).takeIf { it.thumb.isNotBlank() && it.url.isNotBlank() }
                    }
                }
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        throw last
    }
}
