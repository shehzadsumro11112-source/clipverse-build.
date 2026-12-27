package com.clipverse.app.core.push

import com.clipverse.app.core.di.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Tells our server "I just wrote notification X": the server then sends the push to the receiver's phone. */
object PushApi {
    private const val URL = "https://clipverse.click/api/push"
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun send(notifId: String) {
        if (com.clipverse.app.core.util.TestPhone.here(ServiceLocator.appContext)) return        // the computers that try a new version tell nobody
        try {
            val token = ServiceLocator.auth.getIdToken() ?: return
            val body = JSONObject().put("idToken", token).put("notifId", notifId).toString()
                .toRequestBody("application/json".toMediaType())
            withContext(Dispatchers.IO) {
                client.newCall(Request.Builder().url(URL).post(body).build()).execute().close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a missed push is not important
        }
    }
}
