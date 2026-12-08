package com.clipverse.app.core.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.clipverse.app.BuildConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ONE interstitial ad per export: Export tapped -> ad -> ad closed -> export starts.
 * An ad that cannot be loaded (no internet, no fill, slow) NEVER blocks the person: after [LOAD_WAIT_MS] the export just starts.
 * The ad is loaded in advance (when the editor opens and again right after an ad), so it normally shows at once.
 * Ids come from BuildConfig (Google TEST ids until you set your own, see ADS-SETUP.txt).
 */
object ExportAd {
    private const val TAG = "ExportAd"
    private const val LOAD_WAIT_MS = 4000L
    private const val POLL_MS = 150L

    private var ready: InterstitialAd? = null
    private var loading = false
    private var showing = false
    private val main = Handler(Looper.getMainLooper())

    fun init(app: Application) {
        Thread { runCatching { MobileAds.initialize(app) }.onFailure { Log.w(TAG, "init failed", it) } }.start()
    }

    /** Call on the main thread. Does nothing if an ad is already ready or loading. */
    fun preload(ctx: Context) {
        if (ready != null || loading) return
        loading = true
        runCatching {
            InterstitialAd.load(ctx.applicationContext, BuildConfig.ADMOB_INTERSTITIAL_ID, AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) { ready = ad; loading = false }
                    override fun onAdFailedToLoad(error: LoadAdError) { ready = null; loading = false; Log.w(TAG, "ad not loaded: " + error.message) }
                })
        }.onFailure { loading = false; Log.w(TAG, "load failed", it) }
    }

    /** True while an ad is on the screen (use it to ignore a second tap on Export). */
    val isShowing: Boolean get() = showing

    /** Shows one ad (if there is one) and then calls [onDone] exactly once, on the main thread. */
    fun showThen(activity: Activity?, onDone: () -> Unit) {
        val once = AtomicBoolean(false)
        val done = { if (once.compareAndSet(false, true)) { showing = false; onDone() } }
        if (activity == null) { done(); return }
        showing = true
        val first = ready
        if (first != null) { present(activity, first, done); return }
        preload(activity)
        var waited = 0L
        val poll = object : Runnable {
            override fun run() {
                if (once.get()) return
                val ad = ready
                when {
                    ad != null -> present(activity, ad, done)
                    !loading || waited >= LOAD_WAIT_MS -> done()          // failed or too slow: never block the export
                    else -> { waited += POLL_MS; main.postDelayed(this, POLL_MS) }
                }
            }
        }
        main.post(poll)
    }

    private fun present(activity: Activity, ad: InterstitialAd, done: () -> Unit) {
        ready = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { done(); preload(activity) }
            override fun onAdFailedToShowFullScreenContent(error: AdError) { Log.w(TAG, "ad not shown: " + error.message); done() }
        }
        try { ad.show(activity) } catch (t: Throwable) { Log.w(TAG, "show failed", t); done() }
    }
}
