package com.clipverse.app.core.pro

import android.net.Uri

/** More clips / photos picked together with the first one on the Create screen: the Pro Editor adds them after the first. */
object PendingExtras {
    @Volatile var uris: List<Uri> = emptyList()
    @Volatile var firstIsPhoto: Boolean = false
}
