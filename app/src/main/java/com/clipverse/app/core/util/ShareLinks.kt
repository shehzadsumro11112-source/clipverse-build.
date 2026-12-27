package com.clipverse.app.core.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * ClipVerse share links. They point at ClipVerse's own share page (v.clipverse.click): WhatsApp & co. show the video's
 * cover picture there, and on phones with ClipVerse the link opens in the app (Android App Links).
 */
object ShareLinks {
    const val BASE = "https://v.clipverse.click"

    fun video(id: String): String {
        warm(id)
        return "$BASE/s/$id"
    }

    fun user(uid: String, slug: String): String = "$BASE/u/$uid/$slug"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Asks the server to make the preview picture now, so it is ready when WhatsApp looks for it a moment later. */
    private fun warm(id: String) {
        if (runCatching { TestPhone.here(com.clipverse.app.core.di.ServiceLocator.appContext) }.getOrDefault(false)) return
        scope.launch {
            runCatching {
                val c = URL("$BASE/t/$id.jpg").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 30000; c.requestMethod = "GET"
                c.inputStream.use { it.readBytes() }
                c.disconnect()
            }
        }
    }
}
