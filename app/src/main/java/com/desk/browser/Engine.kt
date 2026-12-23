package com.desk.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension

/** One Gecko (Firefox) engine for the whole app. */
object Engine {
    private var runtime: GeckoRuntime? = null

    /** the small built-in helper extension (reading mode) */
    var helper: WebExtension? = null
        private set
    private val waiting = ArrayList<(WebExtension) -> Unit>()

    fun get(context: Context): GeckoRuntime {
        runtime?.let { return it }
        Store.init(context)
        val settings = GeckoRuntimeSettings.Builder()
            .configFilePath(zoomConfig(context))
            .javaScriptEnabled(Store.javaScript)
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(Store.textZoom / 100f)
            .preferredColorScheme(colorScheme())
            .aboutConfigEnabled(false)
            .consoleOutput(false)
            .contentBlocking(blocking())
            .forceUserScalableEnabled(Store.alwaysZoom)
            .doubleTapZoomingEnabled(true)
            .allowInsecureConnections(insecure())
            .trustedRecursiveResolverMode(dohMode())
            .trustedRecursiveResolverUri(dohUri())
            .build()
        val rt = GeckoRuntime.create(context.applicationContext, settings)
        runtime = rt
        rt.webNotificationDelegate = SiteNotes(context.applicationContext)
        installHelper(rt)
        return rt
    }

    /**
     * Engine settings for touch zoom, like Chrome: pinch on every site, double tap to zoom into a block of
     * text, and double tap + slide up/down with one finger to zoom. Written to a small file the engine reads
     * when it starts.
     */
    private fun zoomConfig(context: Context): String {
        val f = java.io.File(context.filesDir, "engine-config.yaml")
        val text = "prefs:\n" +
            "  apz.allow_zooming: true\n" +
            "  apz.allow_double_tap_zooming: true\n" +
            // SCROLL FIX 3.0.10 (old lines kept here, switched off):
            //  - one-touch pinch: a quick tap followed by a swipe was read as "double tap + slide to zoom",
            //    so one finger did not scroll the page. Chrome has no such gesture.
            // "  apz.one_touch_pinch.enabled: true\n" +
            "  apz.android.chrome_fling_physics.enabled: true\n" +
            //  - activate_all_scroll_frames made every scrollable box on a long page its own layer, which
            //    slowed long pages. The engine's own default is used again.
            // boxes that scroll inside a page (side panels, lists, menus) scroll smoothly on their own,
            // even while the page is busy, like the page itself
            // "  apz.wr.activate_all_scroll_frames: true\n" +
            // "  apz.wr.activate_all_scroll_frames_when_fission: true\n" +
            // like Chrome: if a page's touch code is slow, the finger moves the page after 0.2 s instead of waiting 0.4 s
            "  apz.content_response_timeout: 200\n" +
            "  browser.ui.zoom.force-user-scalable: " + Store.alwaysZoom + "\n" +
            // the browser asks the person itself about files that come over http:// (see MainActivity.download)
            "  dom.block_download_insecure: false\n" +
            // a PDF that the site sends as a file is downloaded, like in Chrome (PDF links still open in the browser)
            "  browser.download.open_pdf_attachments_inline: false\n" +
            // the back list and scroll place of a tab are told every 2 seconds (10 is the engine's own choice), so little
            // is lost when the phone closes the browser
            "  browser.sessionstore.interval: 2000\n" +
            // "Find in page": yellow for all matches, orange for the one that is shown, like Chrome
            "  ui.textHighlightBackground: '#ffff00'\n" +
            "  ui.textHighlightForeground: '#000000'\n" +
            "  ui.textSelectAttentionBackground: '#ff9632'\n" +
            "  ui.textSelectAttentionForeground: '#000000'\n" +
            // 3.2: faster loading. More requests at once, bigger network buffers, the engine learns which
            // servers a site needs and connects early, and video buffers a little more / resumes sooner.
            "  network.http.pacing.requests.enabled: false\n" +
            "  network.http.max-persistent-connections-per-server: 10\n" +
            "  network.buffer.cache.size: 262144\n" +
            "  network.buffer.cache.count: 128\n" +
            "  network.predictor.enabled: true\n" +
            "  network.dns.disablePrefetch: false\n" +
            "  media.cache_resume_threshold: 10\n" +
            "  media.cache_readahead_limit: 120\n"
        try {
            if (!f.exists() || f.readText() != text) f.writeText(text)
        } catch (e: Exception) {
            android.util.Log.e("RayanBrowser", "engine config", e)
        }
        return f.absolutePath
    }

    /** Secure DNS (DNS over HTTPS): "TRR first" mode, so if the provider cannot be reached the normal DNS is used. */
    private fun dohMode() = if (Store.dohMode in 1..3) GeckoRuntimeSettings.TRR_MODE_FIRST else GeckoRuntimeSettings.TRR_MODE_OFF

    private fun dohUri() = when (Store.dohMode) {
        2 -> "https://dns.google/dns-query"
        3 -> "https://dns.quad9.net/dns-query"
        else -> "https://mozilla.cloudflare-dns.com/dns-query"
    }

    private fun insecure() = if (Store.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL

    /** Version in assets/ext/clipverse/manifest.json: a phone with an older helper gets the new one. */
    private const val HELPER_VERSION = "2.3"
    private const val HELPER_ID = "helper@clipverse.app"
    private const val HELPER_URI = "resource://android/assets/ext/clipverse/"

    /** what happened to the page helper (shown in "Video finder status") */
    var helperStatus: String = "starting"
        private set

    private fun installHelper(rt: GeckoRuntime) {
        val ctl = rt.webExtensionController
        val ready = { ext: WebExtension? ->
            helperStatus = if (ext == null) "not installed" else "ready " + (ext.metaData.version) +
                (if (ext.flags and WebExtension.Flags.ALLOW_CONTENT_MESSAGING != 0L) "" else " (no page messages!)")
            if (ext != null) {
                helper = ext
                connectBackground(ext)
                for (w in waiting) w(ext)
                waiting.clear()
            }
        }
        val ensure = {
            ctl.ensureBuiltIn(HELPER_URI, HELPER_ID).accept({ ext -> ready(ext) },
                { e ->
                    helperStatus = "install failed: " + (e?.message ?: "error")
                    android.util.Log.e("RayanBrowser", "helper extension", e)
                })
        }
        // an older helper left from a previous version is removed first, so the new page script really runs
        ctl.list().accept({ list ->
            val old = list?.firstOrNull { it.id == HELPER_ID }
            if (old != null && old.metaData.version != HELPER_VERSION) {
                ctl.uninstall(old).accept({ ensure() }, { ensure() })
            } else ensure()
        }, { ensure() })
    }

    // ---------- settings for the helper's background part (data saver, dark websites) ----------
    private var bgPort: WebExtension.Port? = null

    /** data saver is working right now (setting on, and on mobile data when "only mobile data" is on) */
    var saverActive = false
        private set

    /** Called when the network or the data saver setting changes. */
    fun updateSaver(context: Context, metered: Boolean) {
        Store.init(context)
        val now = Store.dataSaver && (!Store.saverMobileOnly || metered)
        val changed = now != saverActive
        saverActive = now
        pushSettings()
        if (changed) resetAutoplay(context)
    }

    /** Data saver held back pictures on these sites (the app offers "Show pictures" for the open one). */
    var onPicturesHeld: ((List<String>) -> Unit)? = null

    fun pushSettings() {
        val port = bgPort ?: return
        try {
            port.postMessage(
                JSONObject().put("type", "settings").put("saver", saverActive)
                    .put("allow", JSONArray(Store.imageSites.toList())).put("dark", Store.pageDark)
            )
        } catch (e: Exception) {
            android.util.Log.e("RayanBrowser", "settings to helper", e)
        }
    }

    private fun connectBackground(ext: WebExtension) {
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                bgPort = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val o = message as? JSONObject ?: return
                        when (o.optString("type")) {
                            "hello" -> pushSettings()
                            "blocked" -> {
                                Store.addBlocked(o.optInt("n"))
                                val a = o.optJSONArray("sites")
                                if (a != null && a.length() > 0) onPicturesHeld?.invoke(List(a.length()) { a.optString(it) })
                            }
                        }
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        if (bgPort === port) bgPort = null
                    }
                })
                pushSettings()
            }
        }, "rayan_bg")
    }

    /**
     * Videos starting by themselves: the engine remembers each site's answer. When data saver goes on or
     * off, the answers are forgotten so every site is asked again with the new setting.
     */
    private fun resetAutoplay(context: Context) {
        val sc = get(context).storageController
        sc.allPermissions.accept({ list ->
            list?.forEach { p ->
                if ((p.permission == PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ||
                        p.permission == PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE) &&
                    p.value != PermissionDelegate.ContentPermission.VALUE_PROMPT
                ) sc.setPermission(p, PermissionDelegate.ContentPermission.VALUE_PROMPT)
            }
        }, { _ -> })
    }

    /** Runs [action] with the helper extension as soon as it is installed. */
    fun withHelper(action: (WebExtension) -> Unit) {
        val h = helper
        if (h != null) action(h) else waiting.add(action)
    }

    /**
     * Fast mode blocks ads, trackers, miners and fingerprinters before they download (Firefox's own lists),
     * so pages need far fewer files. Cross-site cookies are kept per site (Firefox's Total Cookie Protection),
     * which still lets "Continue with Google" sign-in pop-ups work.
     */
    private fun blocking(): ContentBlocking.Settings = ContentBlocking.Settings.Builder()
        .antiTracking(antiTracking())
        .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
        .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
        .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
        .build()

    private fun antiTracking(): Int =
        if (Store.fastMode) ContentBlocking.AntiTracking.DEFAULT or ContentBlocking.AntiTracking.AD or
            ContentBlocking.AntiTracking.CRYPTOMINING or ContentBlocking.AntiTracking.FINGERPRINTING
        else ContentBlocking.AntiTracking.DEFAULT

    fun colorScheme(): Int =
        if (Store.pageDark) GeckoRuntimeSettings.COLOR_SCHEME_DARK else GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM

    fun applySettings(context: Context) {
        val s = get(context).settings
        s.setJavaScriptEnabled(Store.javaScript)
        s.setFontSizeFactor(Store.textZoom / 100f)
        s.setPreferredColorScheme(colorScheme())
        s.contentBlocking.setAntiTracking(antiTracking())
        s.setForceUserScalableEnabled(Store.alwaysZoom)
        s.setAllowInsecureConnections(insecure())
        s.setTrustedRecursiveResolverMode(dohMode())
        s.setTrustedRecursiveResolverUri(dohUri())
        pushSettings()
    }

    /** Starts the engine early (while the screen is still being drawn), so the first page opens sooner. */
    fun warmUp(context: Context) {
        try {
            get(context)
        } catch (e: Throwable) {
            android.util.Log.e("RayanBrowser", "engine warm up", e)
        }
    }

    /** Firefox version of the engine, e.g. "162". */
    val major: String
        get() = try {
            org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION.substringBefore('.')
        } catch (e: Throwable) {
            "140"
        }

    /** Desktop Firefox on Windows: what computer-only sites expect. */
    fun desktopUa(): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:$major.0) Gecko/20100101 Firefox/$major.0"
}
