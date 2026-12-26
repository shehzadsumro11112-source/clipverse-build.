package com.clipverse.app.core.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.clipverse.app.BuildConfig
import com.clipverse.app.feature.join.Gift
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

/**
 * Feed ads (ClipVerse):
 *  - [FeedBanner]: a banner fixed under the feed (its own id ADMOB_BANNER_ID). It sits below the videos, never on top
 *    of a video, and never pauses one.
 *  - [betweenVideos]: one interstitial after every [EVERY] videos, shown only when the person moves on from a video
 *    (never in the middle of one). An ad that is not ready is simply skipped; the next video starts at once.
 * New members see no ads in their first days ([Gift]).
 */
object FeedAds {
    private const val TAG = "FeedAds"
    const val EVERY = 5

    private var ready: InterstitialAd? = null
    private var loading = false
    private var seen = 0
    private var showing = false

    private val unitId: String
        get() = BuildConfig.ADMOB_FEED_INTERSTITIAL_ID.ifBlank { BuildConfig.ADMOB_INTERSTITIAL_ID }

    fun preload(ctx: Context) {
        if (unitId.isBlank()) return          // no interstitial id yet: no feed interstitial at all (never a test ad)
        if (ready != null || loading) return
        loading = true
        runCatching {
            InterstitialAd.load(ctx.applicationContext, unitId, AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) { ready = ad; loading = false }
                    override fun onAdFailedToLoad(error: LoadAdError) { loading = false; Log.w(TAG, "ad not loaded: " + error.message) }
                })
        }.onFailure { loading = false }
    }

    /**
     * Call when the person has moved on from a video (the previous one ended for them). Every [EVERY]th time an ad is
     * shown first if one is ready; [then] runs right away otherwise, or when the ad is closed. Returns true while an
     * ad is being shown (the caller keeps the next video paused until [then]).
     */
    fun betweenVideos(activity: Activity?, instead: () -> Boolean = { false }, then: () -> Unit): Boolean {
        if (activity == null || showing || Gift.adFree()) { then(); return false }
        seen++
        if (seen % EVERY != 0) {
            if (seen % EVERY == EVERY - 1) preload(activity)       // load it one video early
            then(); return false
        }
        if (instead()) { then(); return false }                    // something else stands in the place of this ad
        val ad = ready
        if (ad == null) { preload(activity); then(); return false }
        ready = null
        showing = true
        val once = AtomicBoolean(false)
        val go = { if (once.compareAndSet(false, true)) { showing = false; preload(activity); then() } }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { go() }
            override fun onAdFailedToShowFullScreenContent(error: AdError) { go() }
        }
        return try { ad.show(activity); true } catch (t: Throwable) { go(); false }
    }
}

/** When no ad came, the banner asks again after this time (a test makes it shorter). */
internal var askAgainMs = 60_000L

/**
 * Banner fixed under the feed (anchored adaptive: full width, height chosen by AdMob for this phone).
 * It takes NO space until an ad has really arrived ([onLoaded] true), so there is never an empty strip.
 * With an ad there is a small dark strip above and below it that cannot be tapped: Google wants room between an ad and the
 * buttons of the app (here the menu), so nobody taps an ad by mistake.
 *
 * Google often has no ad at the first try. The ad library asks again by itself only for a banner that can be seen, and this one
 * has no height yet, so it is done here: once a minute, and only while the app is in front.
 */
@Composable
fun FeedBanner(modifier: Modifier = Modifier, onLoaded: (Boolean) -> Unit = {}) {
    // the welcome gift: no ads in the first days. Asked again when somebody joins or logs out.
    val users = remember { runCatching { com.clipverse.app.core.di.ServiceLocator.auth.user }.getOrNull() }
    val uid = users?.collectAsState()?.value?.uid
    if (uid != null && remember(uid) { Gift.adFree() }) { LaunchedEffect(uid) { onLoaded(false) }; return }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    var shown by remember { mutableStateOf(false) }
    var misses by remember { mutableIntStateOf(0) }        // how often no ad came; every miss starts the next wait
    val view = remember {
        AdView(context).apply {
            adUnitId = BuildConfig.ADMOB_BANNER_ID
            setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp))
            adListener = object : com.google.android.gms.ads.AdListener() {
                override fun onAdLoaded() { shown = true; onLoaded(true) }
                // an ad that is there already stays there when the next one does not come: the room for it must stay too
                override fun onAdFailedToLoad(error: LoadAdError) { Log.w("FeedAds", "no banner: " + error.message); misses++ }
            }
            ask()
        }
    }
    LaunchedEffect(view, misses) {
        if (misses == 0 || shown) return@LaunchedEffect
        delay(askAgainMs)
        owner.lifecycle.withResumed { view.ask() }
    }
    DisposableEffect(view, owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) view.resume() else if (e == Lifecycle.Event.ON_PAUSE) view.pause() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); view.destroy() }
    }
    AndroidView(factory = { view }, modifier = modifier.fillMaxWidth().background(Color.Black).padding(top = if (shown) 7.dp else 0.dp, bottom = if (shown) 10.dp else 0.dp))
}

private fun AdView.ask() { if (BuildConfig.ADMOB_BANNER_ID.isNotBlank()) runCatching { loadAd(AdRequest.Builder().build()) } }
