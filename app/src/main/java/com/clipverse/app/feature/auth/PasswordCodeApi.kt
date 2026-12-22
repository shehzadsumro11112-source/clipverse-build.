package com.clipverse.app.feature.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * "Forgot password?" inside ClipVerse: the owner's server sends a 6-digit code to the email, then sets the new
 * password when the right code comes back. No password or code is ever kept in the app.
 */
object PasswordCodeApi {
    private const val BASE = "https://account.clipverse.duckdns.org/password"
    private val json = "application/json".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    sealed class Result {
        data object Ok : Result()
        /** the server has no email sender yet: use Firebase's reset link instead */
        data object NotSetUp : Result()
        data class Failed(val message: String) : Result()
    }

    private suspend fun post(path: String, body: JSONObject): Result = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(BASE + path).post(body.toString().toRequestBody(json)).build()
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val j = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
                when {
                    r.isSuccessful -> Result.Ok
                    j.optString("error") == "mail_not_set_up" -> Result.NotSetUp
                    else -> Result.Failed(j.optString("message").ifBlank { "Something went wrong. Please try again." })
                }
            }
        } catch (e: Exception) {
            Result.Failed("No internet connection. Please check your network.")
        }
    }

    suspend fun sendCode(email: String): Result = post("/send", JSONObject().put("email", email.trim()))

    suspend fun setPassword(email: String, code: String, password: String): Result =
        post("/confirm", JSONObject().put("email", email.trim()).put("code", code.trim()).put("password", password))
}
