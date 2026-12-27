package com.clipverse.app.core.push

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A tapped notification asks the app to open one video. MainActivity puts the id here, AppNavigation opens it and clears it.
 */
object PendingOpen {
    val videoId = MutableStateFlow<String?>(null)
    /** A tapped profile link (https://v.clipverse.click/u/<uid>/...) asks the app to open that person's page. */
    val userId = MutableStateFlow<String?>(null)

    /** A tapped wish link (https://v.clipverse.click/w/<design>): the design to open, "" = the list of designs. */
    val wish = MutableStateFlow<String?>(null)

    /** A tapped Catch It link (https://v.clipverse.click/c/<code>); "" = its first page. */
    val catchCode = MutableStateFlow<String?>(null)
    /** A tapped One Roof link (https://v.clipverse.click/r/<code>). */
    val roofCode = MutableStateFlow<String?>(null)
    /** The link of a Living Shadow video (https://v.clipverse.click/shadow). */
    val shadow = MutableStateFlow(false)

    /** A tapped message notification: the person who wrote */
    val chatWith = MutableStateFlow<String?>(null)

    const val EXTRA_VID = "vid"

    /** Reads the video id that a push (or our own local notification) put into the launch intent. */
    fun fromIntent(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_VID)?.removePrefix("v_")?.trim().orEmpty()
        if (id.isNotBlank()) videoId.value = id
        intent?.getStringExtra("chat")?.takeIf { ID.matches(it) }?.let { chatWith.value = it }
        intent?.getStringExtra("catch")?.takeIf { CODE.matches(it) }?.let { catchCode.value = it }
        intent?.getStringExtra("roof")?.takeIf { CODE.matches(it) }?.let { roofCode.value = it }
        // a ClipVerse share link that was tapped somewhere (WhatsApp, browser ...)
        val data = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && data != null) fromLink(data.host, data.pathSegments ?: emptyList())
    }

    private val ID = Regex("^[A-Za-z0-9_-]{4,64}$")
    private val CODE = Regex("^[A-Za-z0-9]{6,12}$")

    /** /s/<video>, /u/<uid>/<name>, /w/<design>, /c/<catch code> or /r/<room code> on a ClipVerse address. */
    fun fromLink(host: String?, segments: List<String>) {
        if (host == null || !(host == "clipverse.click" || host.endsWith(".clipverse.click"))) return
        if (segments.firstOrNull() == "w") { wish.value = segments.getOrNull(1)?.takeIf { Regex("^[a-z]{2,20}$").matches(it) }.orEmpty(); return }
        if (segments.firstOrNull() == "c") { catchCode.value = segments.getOrNull(1)?.takeIf { CODE.matches(it) }.orEmpty(); return }
        if (segments.firstOrNull() == "r") { roofCode.value = segments.getOrNull(1)?.takeIf { CODE.matches(it) }.orEmpty(); return }
        if (segments.firstOrNull() == "shadow") { shadow.value = true; return }
        val key = segments.getOrNull(1)?.takeIf { ID.matches(it) } ?: return
        when (segments.firstOrNull()) {
            "s", "v", "watch" -> videoId.value = key
            "u" -> userId.value = key
        }
    }
}
