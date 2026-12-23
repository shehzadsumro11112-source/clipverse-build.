package com.desk.browser

import android.graphics.Bitmap
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

class Tab(val id: Long, val incognito: Boolean, var session: GeckoSession) {
    var title: String = ""
    var url: String = ""
    var isHome: Boolean = true
    var pinned: Boolean = false
    var lastUsed: Long = 0L
    var desktop: Boolean = false
    /** the page that opened this tab (link with target=_blank / window.open) */
    var opener: Tab? = null
    /** the tab has shown a page (a tab that only downloads a file never does) */
    var painted: Boolean = false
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
    /** a pop-up (window.open): the engine opens it itself, linked to the page that opened it */
    var opening: Boolean = false
    /** the helper extension's connection to this tab's page (reading mode) */
    var port: WebExtension.Port? = null
    /** connections from the page and its frames for the video download button */
    val videoPorts = ArrayList<WebExtension.Port>()
    /** the page has a video (the download button may show) */
    var hasVideo: Boolean = false
    /** where the main video is on the screen (pixels inside the page), when the page told us */
    var videoRect: FloatArray? = null
    /** counters shown in "Video finder status" (helps find what fails on a phone) */
    var videoReports: Int = 0
    var playerEvents: Int = 0
    /** the page's sound/video player (for Play/Pause from the notification and the floating window) */
    var media: org.mozilla.geckoview.MediaSession? = null
    var mediaPlaying: Boolean = false
    var mediaTitle: String = ""
    /** what the page's own script says about its main video */
    var videoPlaying: Boolean = false
    /** the user is really watching a stream here (playing with sound, long, big): only then the ⬇ button */
    var watching: Boolean = false
    var videoW: Int = 0
    var videoH: Int = 0
    /** tab group name ("" = no group) and its colour (index in MainActivity.GROUP_COLORS) */
    var group: String = ""
    var groupColor: Int = 0
    /** the helper extension's connection for saved passwords */
    var passPort: WebExtension.Port? = null
    /** how far the page is scrolled (pixels), used by pull to refresh */
    var scrollY: Int = 0
}
