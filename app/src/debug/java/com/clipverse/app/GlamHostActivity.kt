package com.clipverse.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.feature.upload.CameraScreen

/** Debug builds only: opens the camera page alone, for the phone test of Glam Camera and Hide My Face. */
class GlamHostActivity : ComponentActivity() {
    companion object { @Volatile var result: Uri? = null; @Volatile var ended: String? = null; @Volatile var photo: android.graphics.Bitmap? = null; @Volatile var chosen: com.clipverse.app.feature.glam.GlamSettings? = null; @Volatile var filter: String? = null }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        result = null; ended = null; photo = null; chosen = null; val f = filter; filter = null
        setContent { ClipVerseTheme { CameraScreen(onDone = { result = it; ended = "done"; finish() }, onClose = { ended = "closed"; finish() }, onFallback = { ended = "fallback"; finish() }, onPhoto = { b, s -> photo = b; chosen = s; ended = "photo"; finish() }, filter = f) } }
    }
}
