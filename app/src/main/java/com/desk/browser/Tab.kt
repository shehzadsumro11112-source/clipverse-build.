package com.desk.browser

import android.graphics.Bitmap
import android.webkit.WebView
import androidx.webkit.ScriptHandler

class Tab(val id: Long, val incognito: Boolean, val webView: WebView) {
    var title: String = ""
    var url: String = ""
    var isHome: Boolean = true
    var desktop: Boolean = false
    var loading: Boolean = false
    var progress: Int = 0
    var icon: Bitmap? = null
    /** URL restored from last session, loaded only when the tab is opened (saves memory). */
    var pendingUrl: String? = null
    var scriptHandler: ScriptHandler? = null
    /** when the browser last sent this tab from a "use your computer" page to the real page */
    var lastFix: Long = 0L
    /** video files and streams this page loaded (for the download button) */
    val media: MutableList<String> = ArrayList()
    /** the phone's own client hints, put back when Desktop Mode is turned off */
    var phoneMetadata: Any? = null
}
