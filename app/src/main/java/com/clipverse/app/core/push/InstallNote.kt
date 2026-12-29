package com.clipverse.app.core.push

import android.content.Context
import android.util.Log
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener

/**
 * Somebody got a Catch It or One Roof link and did not have ClipVerse: the page sent the person to Google Play with a note (the code of the link).
 * Google Play keeps this note, and the app reads it once at its first start, so the friend's throw opens by itself.
 */
object InstallNote {
    private const val DONE = "install_note_read"

    /** the codes in a note like utm_source=catch&cv_c=aB3xY7k2 */
    fun codes(note: String?): Pair<String?, String?> {
        fun of(k: String) = note?.split('&')?.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.takeIf { Regex("^[A-Za-z0-9]{6,12}$").matches(it) }
        return of("cv_c") to of("cv_r")
    }

    /** where the person found ClipVerse, in one word: the name in the link (facebook, whatsapp, wish, catch ...). "" = found it in Google Play itself. */
    fun source(note: String?): String {
        val p = note.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val s = p["utm_source"].orEmpty().lowercase(java.util.Locale.US).filter { it in 'a'..'z' || it in '0'..'9' || it in "._-" }.take(24)
        return if (!p["gclid"].isNullOrBlank()) "google-ads" else if (s.startsWith("google") || s.contains("20set")) "" else s
    }

    /** The word of [source]; waits a moment, because Google Play tells it only after the first start has begun. */
    suspend fun from(ctx: Context): String {
        val p = ctx.applicationContext.getSharedPreferences("install", Context.MODE_PRIVATE)
        repeat(20) { if (p.getBoolean(DONE, false)) return p.getString("from", "").orEmpty(); kotlinx.coroutines.delay(300) }
        return p.getString("from", "").orEmpty()
    }

    fun readOnce(ctx: Context) {
        val app = ctx.applicationContext; val p = app.getSharedPreferences("install", Context.MODE_PRIVATE)
        if (p.getBoolean(DONE, false)) return
        // an update of an app that was there before has no new note
        val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        if (info != null && info.lastUpdateTime - info.firstInstallTime > 60_000L) { p.edit().putBoolean(DONE, true).apply(); return }
        try {
            val c = InstallReferrerClient.newBuilder(app).build()
            c.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(code: Int) {
                    if (code == InstallReferrerClient.InstallReferrerResponse.OK) runCatching {
                        val note = c.installReferrer.installReferrer; val (a, b) = codes(note); p.edit().putString("from", source(note)).putBoolean(DONE, true).apply()
                        if (a != null) PendingOpen.catchCode.value = a else if (b != null) PendingOpen.roofCode.value = b
                    }.onFailure { Log.w("InstallNote", "read", it) }
                    else if (code == InstallReferrerClient.InstallReferrerResponse.FEATURE_NOT_SUPPORTED) p.edit().putBoolean(DONE, true).apply()
                    runCatching { c.endConnection() }
                }
                override fun onInstallReferrerServiceDisconnected() {}
            })
        } catch (e: Throwable) { Log.w("InstallNote", "connect", e) }
    }
}
