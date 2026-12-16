package com.clipverse.app.vexora

import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow

/** ClipVerse: a video shared into the app (from VEXORA's "Post to ClipVerse" or any app). The post screen takes it. */
object SharedVideo {
    val uri = MutableStateFlow<Uri?>(null)

    fun fromIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("video/") != true) return
        val u: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        if (u != null) uri.value = u
    }
}
