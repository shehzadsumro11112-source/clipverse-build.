package com.desk.browser

import android.app.Activity
import android.widget.FrameLayout
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/**
 * AdMob banners on Rayan Search (the browser's own page). Never on other websites: AdMob does not allow
 * ads around someone else's site.
 *
 * ADS ARE OFF for now: the AdMob ids moved to the ClipVerse app (Rayan Browser is not live yet). When Rayan gets
 * its own AdMob app, put its banner ids here, its app id in AndroidManifest.xml, and set ENABLED = true.
 * Only public ids go here; never any secret or access key.
 */
object Ads {
    const val ENABLED = false
    const val BANNER_TOP = ""
    const val BANNER_BOTTOM = ""

    /**
     * AdSense for Search: put your publisher id here once AdSense approves it (e.g. "partner-pub-123…").
     * While it is empty only the AdMob banners show.
     */
    const val AFS_PUBLISHER_ID = ""

    @Volatile private var started = false
    @Volatile private var ready = false
    private val waiting = ArrayList<() -> Unit>()

    /** Asks for consent where the law needs it (Europe/UK), then starts AdMob once. */
    fun start(activity: Activity, then: () -> Unit) {
        if (!ENABLED || BANNER_TOP.isEmpty()) return      // no ads: AdMob is not started, nothing is loaded
        if (ready) { then(); return }
        synchronized(waiting) { waiting.add(then) }
        if (started) return
        started = true
        val info = UserMessagingPlatform.getConsentInformation(activity)
        val go = {
            if (info.canRequestAds()) {
                MobileAds.initialize(activity.applicationContext) {
                    ready = true
                    val list = synchronized(waiting) { ArrayList(waiting).also { waiting.clear() } }
                    activity.runOnUiThread { list.forEach { it() } }
                }
            } else started = false
        }
        info.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { go() }
        }, { go() })
    }

    /** a banner as wide as the screen in [box] */
    fun banner(activity: Activity, box: FrameLayout, unit: String): AdView {
        val view = AdView(activity)
        view.adUnitId = unit
        val widthDp = (activity.resources.displayMetrics.widthPixels / activity.resources.displayMetrics.density).toInt()
        view.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp))
        box.removeAllViews()
        box.addView(view)
        view.loadAd(AdRequest.Builder().build())
        return view
    }
}
