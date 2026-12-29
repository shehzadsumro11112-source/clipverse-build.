package com.clipverse.app.core.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.clipverse.app.BuildConfig
import com.clipverse.app.feature.join.Gift
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import java.util.concurrent.atomic.AtomicBoolean

/**
 * TWO interstitial ads per export: Export tapped -> ad 1 -> closed -> ad 2 -> closed -> export starts.
 *
 *  - Both ads are loaded when the editor opens (two separate ad objects), so they normally show at once.
 *  - One shared budget of [WAIT_BUDGET_MS] (10 s) for both ads together, counted only while WAITING for an ad to
 *    load. The time the person spends looking at an ad is not counted. Example: ad 1 needs 6 s to arrive -> ad 2
 *    gets only the 4 s that are left.
 *  - An ad that is not ready when the budget runs out is skipped. No internet / no ad: the export starts after at
 *    most 10 s. The person is never stuck.
 *  - Ads only come from the Export button ([showThen]); never on back or when the app closes.
 * Ids: ADMOB_INTERSTITIAL_ID and ADMOB_INTERSTITIAL_ID_2 (gradle.properties / GitHub Secrets, see ADS-SETUP.txt).
 */
object ExportAd {
    private const val TAG = "ExportAd"
    const val WAIT_BUDGET_MS = 10_000L
    private const val POLL_MS = 100L

    /** One preloaded ad (its own id and its own ad object). */
    private class Slot(val unitId: String) {
        var ready: InterstitialAd? = null
        var loading = false
        fun load(ctx: Context) {
            if (ready != null || loading || !AdConsent.mayAsk(ctx)) return        // in Europe only after the person has been asked
            loading = true
            runCatching {
                InterstitialAd.load(ctx.applicationContext, unitId, AdRequest.Builder().build(),
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) { ready = ad; loading = false }
                        override fun onAdFailedToLoad(error: LoadAdError) { ready = null; loading = false; Log.w(TAG, "ad not loaded: " + error.message) }
                    })
            }.onFailure { loading = false; Log.w(TAG, "load failed", it) }
        }
    }

    private val slots by lazy {
        val second = BuildConfig.ADMOB_INTERSTITIAL_ID_2.ifBlank { BuildConfig.ADMOB_INTERSTITIAL_ID }
        listOf(Slot(BuildConfig.ADMOB_INTERSTITIAL_ID), Slot(second))
    }
    private var showing = false
    private val main = Handler(Looper.getMainLooper())

    fun init(app: Application) {
        AdConsent.whenAllowed(app) { Thread { runCatching { MobileAds.initialize(app) }.onFailure { Log.w(TAG, "init failed", it) } }.start() }
    }

    /** Call on the main thread (the editor calls it when it opens). Loads both ads that are not ready or loading. */
    fun preload(ctx: Context) {
        if (BuildConfig.ADMOB_INTERSTITIAL_ID.isBlank() || Gift.adFree()) return
        slots.forEach { it.load(ctx) }
    }

    /** Wish videos: only one ad is loaded ... */
    fun preloadOne(ctx: Context) { if (BuildConfig.ADMOB_INTERSTITIAL_ID.isNotBlank() && !Gift.adFree()) slots[0].load(ctx) }

    /** ... and shown while the video is being made. Nobody waits for it: when it is not ready there is no ad. */
    fun showOne(activity: Activity?, onDone: () -> Unit = {}) {
        val ad = slots.takeIf { BuildConfig.ADMOB_INTERSTITIAL_ID.isNotBlank() }?.get(0)?.ready
        if (activity == null || ad == null || showing || Gift.adFree()) { onDone(); return }
        showing = true
        present(activity, slots[0], ad) { showing = false; onDone() }
    }

    /** True while the ads are on the screen (use it to ignore a second tap on Export). */
    val isShowing: Boolean get() = showing

    /** Shows up to two ads within the shared 10 s waiting budget, then calls [onDone] exactly once, on the main thread. */
    fun showThen(activity: Activity?, onDone: () -> Unit) {
        val once = AtomicBoolean(false)
        val done = { if (once.compareAndSet(false, true)) { showing = false; onDone() } }
        if (activity == null || BuildConfig.ADMOB_INTERSTITIAL_ID.isBlank() || Gift.adFree()) { done(); return }   // no id yet, or the welcome gift of a new member: export at once
        showing = true
        preload(activity)
        val budget = Budget(WAIT_BUDGET_MS)
        showSlot(activity, 0, budget) { showSlot(activity, 1, budget) { done() } }
    }

    /** Counts only waiting time: [startWait] / [stopWait] around each wait for an ad. */
    class Budget(private var leftMs: Long) {
        private var since = -1L
        fun startWait() { if (since < 0) since = SystemClock.elapsedRealtime() }
        fun stopWait() { if (since >= 0) { leftMs -= SystemClock.elapsedRealtime() - since; since = -1L } }
        fun left(): Long = if (since < 0) leftMs else leftMs - (SystemClock.elapsedRealtime() - since)
    }

    private fun showSlot(activity: Activity, index: Int, budget: Budget, next: () -> Unit) {
        val slot = slots[index]
        val ad = slot.ready
        if (ad != null) { present(activity, slot, ad, next); return }
        if (budget.left() <= 0 || (!slot.loading && slot.ready == null)) {
            // out of time, or this ad could not be loaded: skip it
            if (!slot.loading) slot.load(activity)       // try again for the next export
            next(); return
        }
        budget.startWait()
        val poll = object : Runnable {
            override fun run() {
                val r = slot.ready
                when {
                    r != null -> { budget.stopWait(); present(activity, slot, r, next) }
                    !slot.loading || budget.left() <= 0 -> { budget.stopWait(); next() }   // failed or too slow: skip
                    else -> main.postDelayed(this, POLL_MS)
                }
            }
        }
        main.post(poll)
    }

    private fun present(activity: Activity, slot: Slot, ad: InterstitialAd, next: () -> Unit) {
        slot.ready = null
        val once = AtomicBoolean(false)
        val go = { if (once.compareAndSet(false, true)) { slot.load(activity); next() } }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { go() }
            override fun onAdFailedToShowFullScreenContent(error: AdError) { Log.w(TAG, "ad not shown: " + error.message); go() }
        }
        try { ad.show(activity) } catch (t: Throwable) { Log.w(TAG, "show failed", t); go() }
    }
}
