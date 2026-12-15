package com.desk.browser

import android.graphics.Bitmap
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

class Tab(val id: Long, val incognito: Boolean, var session: GeckoSession) {
    var title: String = ""
    var url: String = ""
    var isHome: Boolean = true
    var desktop: Boolean = false
    var loading: Boolean = false
    var progress: Int = 0
    var secure: Boolean = false
    var canBack: Boolean = false
    var canForward: Boolean = false
    var icon: Bitmap? = null
    /** URL restored from last session, loaded only when the tab is opened (saves memory). */
    var pendingUrl: String? = null
    /** when the browser last sent this tab from a "use your computer" page to the real page */
    var lastFix: Long = 0L
    /** the helper extension's connection to this tab's page (reading mode) */
    var port: WebExtension.Port? = null
}
