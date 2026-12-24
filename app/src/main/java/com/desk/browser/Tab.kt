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
    var loading: Boolean = false
    var progress: Int = 0
    var secure: Boolean = false
    var canBack: Boolean = false
    var canForward: Boolean = false
    var icon: Bitmap? = null
    /** name of this tab's picture and state on the phone */
    var key: String = java.util.UUID.randomUUID().toString().take(13)
    /** the page is not in memory (restored after a start, or put to sleep): it opens again when the tab is chosen */
    var asleep: Boolean = false
    /** the engine's own state of the tab: back and forward list, place on the page, typed text */
    var state: GeckoSession.SessionState? = null
    /** the same as text, for the phone's storage; [stateOf] says which state it was made from */
    var stateText: String? = null
    var stateOf: GeckoSession.SessionState? = null
    /** address the person asked for that is still loading (the address bar shows it; [url] is the page on the screen) */
    var loadingUrl: String? = null
    /** "https://" was added by the browser: if it does not answer, http:// is tried */
    var guessed: String? = null
    /** a page has been opened in this tab (a tab that only downloads a file never does) */
    var committed: Boolean = false
    /** opened again from its address after a start, and its page has not come yet */
    var woken: Boolean = false
    /** opened by another app: Back on its first page goes back to that app */
    var external: Boolean = false
    /** the page did not open because there was no internet: it is loaded again when the internet is back */
    var offlineError: Boolean = false
    /** the browser's own "This site can't be reached" page is shown */
    var failed: Boolean = false
    /** small picture for the tab screen */
    var thumb: Bitmap? = null
    var security: GeckoSession.ProgressDelegate.SecurityInformation? = null
    /** name from the site's own app manifest ("Add to Home screen") */
    var appName: String = ""
    /** times the page's engine stopped lately */
    var crashes: Int = 0
    var crashTime: Long = 0L
    /** message windows of this page in a row, and "no more windows from this page" */
    var alerts: Int = 0
    var noAlerts: Boolean = false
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
    var play: Playing? = null
    val media: org.mozilla.geckoview.MediaSession? get() = play?.media
    val mediaPlaying: Boolean get() = play?.playing == true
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
}
