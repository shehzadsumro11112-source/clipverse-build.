package com.clipverse.app.core.pro

import android.net.Uri

/** A video made inside the app (AI Lab): the create screen opens it in the editor instead of asking for a gallery pick. */
object PendingVideo {
    @Volatile var uri: Uri? = null
}
