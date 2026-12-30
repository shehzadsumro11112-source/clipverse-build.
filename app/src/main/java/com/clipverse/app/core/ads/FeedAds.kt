package com.clipverse.app.core.ads

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.withResumed
import com.clipverse.app.BuildConfig
import com.clipverse.app.core.util.findActivity
import com.clipverse.app.feature.join.Gift
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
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
 *    of a video, and never pauses one. There is one for the whole app ([Banner]).
 *  - [betweenVideos]: one interstitial after every [EVERY] videos, shown only when the person moves on from a video
 *    (never in the middle of one). An ad that is not ready is simply skipped; the next video starts at once.
 * Everybody sees them, new members too. Only who was promised some days without ads by an older version ([Gift]) still has them.
 */
object FeedAds {
    private const val TAG = "FeedAds"
    const val EVERY = 5
    /** a guest is invited to join after the third video, so the invitation never takes the place of an ad */
    private const val INVITE = 3

    private var ready: InterstitialAd? = null
    private var loading = false
    private var seen = 0
    private var showing = false

    private val unitId: String
        get() = BuildConfig.ADMOB_FEED_INTERSTITIAL_ID.ifBlank { BuildConfig.ADMOB_INTERSTITIAL_ID }

    fun preload(ctx: Context) {
        if (unitId.isBlank()) return          // no interstitial id yet: no feed interstitial at all (never a test ad)
        if (ready != null || loading || !AdConsent.mayAsk(ctx)) return      // in Europe only after the person has been asked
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
    fun betweenVideos(activity: Activity?, invite: () -> Boolean = { false }, then: () -> Unit): Boolean {
        if (activity == null || showing || Gift.adFree()) { then(); return false }
        seen++
        if (seen % EVERY == INVITE && invite()) { then(); return false }
        if (seen % EVERY != 0) {
            if (seen % EVERY == EVERY - 1) preload(activity)       // load it one video early
            then(); return false
        }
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

/** When no ad came, the banner asks again after this time, the first two times after half of it (a test makes it shorter). */
internal var askAgainMs = 60_000L
internal var bannerClock: () -> Long = { SystemClock.elapsedRealtime() }

/**
 * The one banner of the app. Home and My World show the same one: an ad that has come stays when the person goes to another page and
 * comes back. Before, every page made its own banner and threw it away again; when Google had no ad at the next moment, the place
 * stayed empty although there had been an ad a second ago.
 */
internal class Banner(owner: ComponentActivity, val widthDp: Int) : LifecycleEventObserver {
    var shown by mutableStateOf(false)
        private set
    /** how often no ad came; every miss starts the next wait */
    var misses by mutableIntStateOf(0)
        private set
    private var asked = 0L
    /** false = no ad was asked for yet: somebody in Europe has not answered the question about ads */
    var begun = false
        private set
    private val places = ArrayList<ViewGroup>()
    private var front = false
    private var awake = false
    val heightPx: Int
    val view = AdView(owner)

    init {
        val size = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(owner, widthDp)
        heightPx = size.getHeightInPixels(owner)
        view.adUnitId = BuildConfig.ADMOB_BANNER_ID
        view.setAdSize(size)
        view.adListener = object : AdListener() {
            override fun onAdLoaded() { shown = true }
            // an ad that is there already stays there when the next one does not come: the room for it must stay too
            override fun onAdFailedToLoad(error: LoadAdError) { Log.w("FeedAds", "no banner: " + error.message); misses++ }
        }
        owner.lifecycle.addObserver(this)
        ask()
    }

    fun ask() {
        if (!AdConsent.mayAsk(view.context)) return
        begun = true; asked = bannerClock(); Log.i("FeedAds", "asks for a banner")
        if (BuildConfig.ADMOB_BANNER_ID.isNotBlank()) runCatching { view.loadAd(AdRequest.Builder().build()) }
    }

    /** the time until the next try, counted from the last one: going from page to page does not start the wait again */
    fun left(): Long = (asked + (if (misses <= 2) askAgainMs / 2 else askAgainMs) - bannerClock()).coerceAtLeast(0L)

    /** The page that opened last shows it. When that page goes, the one before gets it back (two pages are there while they change). */
    fun enter(place: ViewGroup) { places += place; seat() }
    fun leave(place: ViewGroup) { places -= place; if (view.parent === place) place.removeView(view); seat() }
    private fun seat() {
        val p = places.lastOrNull()
        if (p != null && view.parent !== p) {
            (view.parent as? ViewGroup)?.removeView(view)
            p.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
        rest()
    }
    /** awake only while a page shows it and the app is in front */
    private fun rest() { val on = front && places.isNotEmpty(); if (on != awake) { awake = on; if (on) view.resume() else view.pause() } }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> { front = true; rest() }
            Lifecycle.Event.ON_PAUSE -> { front = false; rest() }
            Lifecycle.Event.ON_DESTROY -> end()
            else -> {}
        }
    }

    fun end() { all.values.remove(this); places.clear(); (view.parent as? ViewGroup)?.removeView(view); view.destroy() }

    companion object {
        private val all = HashMap<ComponentActivity, Banner>()
        fun of(owner: ComponentActivity, widthDp: Int): Banner {
            all[owner]?.let { if (it.widthDp == widthDp) return it; owner.lifecycle.removeObserver(it); it.end() }     // the phone was turned
            return Banner(owner, widthDp).also { all[owner] = it }
        }
        fun isThere(owner: ComponentActivity?): Boolean = owner != null && all[owner]?.shown == true
    }
}

/** Is there an ad under the feed already when a page opens? Then its room is kept from the first moment. */
fun bannerThere(ctx: Context): Boolean = Banner.isThere(findActivity(ctx) as? ComponentActivity) && !Gift.adFree()

/**
 * Banner fixed under the feed (anchored adaptive: full width, height chosen by AdMob for this phone).
 * It takes NO space until an ad has really arrived ([onLoaded] true), so there is never an empty strip.
 * With an ad there is a small dark strip above and below it that cannot be tapped: Google wants room between an ad and the
 * buttons of the app (here the menu), so nobody taps an ad by mistake.
 *
 * Google often has no ad at the first try. The ad library asks again by itself only for a banner that can be seen, and this one
 * has no height yet, so it is done here: after half a minute, then once a minute, and only while the app is in front.
 */
@Composable
fun FeedBanner(modifier: Modifier = Modifier, onLoaded: (Boolean) -> Unit = {}) {
    // days without ads that an older version promised. Asked again when somebody joins or logs out.
    val users = remember { runCatching { com.clipverse.app.core.di.ServiceLocator.auth.user }.getOrNull() }
    val uid = users?.collectAsState()?.value?.uid
    if (uid != null && remember(uid) { Gift.adFree() }) { LaunchedEffect(uid) { onLoaded(false) }; return }
    val context = LocalContext.current
    val owner = findActivity(context) as? ComponentActivity ?: return
    val widthDp = LocalConfiguration.current.screenWidthDp
    val banner = remember(owner, widthDp) { Banner.of(owner, widthDp) }
    val place = remember(banner) { FrameLayout(context) }
    DisposableEffect(place) { banner.enter(place); onDispose { banner.leave(place) } }
    LaunchedEffect(banner, banner.shown) { if (banner.shown) onLoaded(true) }
    LaunchedEffect(banner, AdConsent.allowed) { if (!banner.begun) banner.ask() }
    LaunchedEffect(banner, banner.misses) {
        if (banner.misses == 0 || banner.shown) return@LaunchedEffect
        delay(banner.left())
        owner.lifecycle.withResumed { if (!banner.shown) banner.ask() }
    }
    val room = if (banner.shown) banner.heightPx else 0
    key(place) {
        AndroidView(
            factory = { place },
            // the room is the height of the ad, also while the next page has the ad already (then nothing jumps)
            modifier = modifier.fillMaxWidth().background(Color.Black).padding(top = if (banner.shown) 7.dp else 0.dp, bottom = if (banner.shown) 10.dp else 0.dp).layout { m, c ->
                val p = m.measure(Constraints(minWidth = c.maxWidth, maxWidth = c.maxWidth, minHeight = 0, maxHeight = banner.heightPx))
                layout(c.maxWidth, room) { if (room > 0) p.place(0, 0) }
            }
        )
    }
}
