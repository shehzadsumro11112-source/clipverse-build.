package com.clipverse.app.core.push

import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.util.ShareLinks
import com.clipverse.app.core.util.TestPhone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Tells ClipVerse's own server that a message was written: it looks at the message itself and sends the push to the other phone. */
object ChatPush {
    private val client by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build() }

    suspend fun send(chat: String, message: String) {
        if (TestPhone.here(ServiceLocator.appContext)) return
        try {
            val token = ServiceLocator.auth.getIdToken() ?: return
            val body = JSONObject().put("chat", chat).put("msg", message).toString().toRequestBody("application/json".toMediaType())
            withContext(Dispatchers.IO) { client.newCall(Request.Builder().url("${ShareLinks.BASE}/chat/push").header("Authorization", "Bearer $token").post(body).build()).execute().close() }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { /* a missed push is not important: the message is there */ }
    }
}
