package com.clipverse.app.core.pro

/**
 * A tool tapped on the Edit home ("Auto captions", "AutoCut", "Background Remove"): the Pro Editor runs it as soon as the
 * chosen video is loaded. Values: "captions", "autocut", "bgremove". The editor clears it after use.
 */
object PendingAuto {
    @Volatile var action: String? = null
}
