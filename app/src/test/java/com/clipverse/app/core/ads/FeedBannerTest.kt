package com.clipverse.app.core.ads

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.snapshots.Snapshot
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.BaseAdView
import com.google.android.gms.ads.LoadAdError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowViewGroup
import java.util.concurrent.TimeUnit

/** The banner under the feed: no ad at the first try is not the end, and an ad that is there stays. Only with UI_TEST=1. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [FeedBannerTest.Counting::class], instrumentedPackages = ["com.google.android.gms.ads.BaseAdView"])
class FeedBannerTest {
    /** counts the requests instead of sending them, and remembers whether the banner rests */
    @Implements(BaseAdView::class)
    class Counting : ShadowViewGroup() {
        @Implementation fun loadAd(request: AdRequest) { asked++ }
        @Implementation fun resume() { awake = true }
        @Implementation fun pause() { awake = false }
        @Implementation fun destroy() { awake = false }
        companion object { var asked = 0; var awake = false }
    }

    @Before fun start() { Counting.asked = 0; assertEquals("a real minute in the app", 60_000L, askAgainMs); askAgainMs = 600L }
    @After fun end() { askAgainMs = 60_000L }
    private fun find(v: View): AdView? = v as? AdView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
    private fun pass(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS); Thread.sleep(5) } }
    private val none = LoadAdError(3, "No fill.", "com.google.android.gms.ads", null, null)

    @Test fun asksAgainAndKeepsAnAd() {
        assumeTrue(System.getenv("UI_TEST") == "1")
        val told = ArrayList<Boolean>(); val page = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        page.get().setContent { Column { FeedBanner(onLoaded = { told += it }) } }; pass(1500)
        val ad = find(page.get().window.decorView)!!
        assertEquals("one request when the page opens", 1, Counting.asked); assertTrue(Counting.awake)
        // no ad: nothing is shown, and a while later it asks again, as often as needed
        ad.adListener.onAdFailedToLoad(none); pass(250); assertEquals("not too early", 1, Counting.asked)
        pass(900); assertEquals(2, Counting.asked); pass(900); assertEquals("only one request for each answer", 2, Counting.asked)
        ad.adListener.onAdFailedToLoad(none); pass(1150); assertEquals(3, Counting.asked); assertEquals(emptyList<Boolean>(), told)
        // the app is not in front: it waits
        ad.adListener.onAdFailedToLoad(none); pass(100); page.pause().stop(); pass(1500); assertFalse(Counting.awake); assertEquals("no request from behind", 3, Counting.asked)
        page.restart().start().resume(); pass(300); assertEquals("back in front", 4, Counting.asked); assertTrue(Counting.awake)
        // the ad is there; when the next one does not come it stays, and nothing is asked twice (the library renews an ad that can be seen)
        ad.adListener.onAdLoaded(); pass(300); assertEquals(listOf(true), told)
        ad.adListener.onAdFailedToLoad(none); pass(1500); assertEquals("the room for the ad stays", listOf(true), told); assertEquals(4, Counting.asked)
        page.pause().stop().destroy(); assertFalse(Counting.awake)
    }
}
