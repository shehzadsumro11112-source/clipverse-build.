package com.clipverse.app.core.push

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A tapped notification asks the app to open one video. MainActivity puts the id here, AppNavigation opens it and clears it.
 */
object PendingOpen {
    val videoId = MutableStateFlow<String?>(null)

    const val EXTRA_VID = "vid"

    /** Reads the video id that a push (or our own local notification) put into the launch intent. */
    fun fromIntent(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_VID)?.removePrefix("v_")?.trim().orEmpty()
        if (id.isNotBlank()) videoId.value = id
    }
}
