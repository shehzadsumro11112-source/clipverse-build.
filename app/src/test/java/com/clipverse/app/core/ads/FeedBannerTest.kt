package com.clipverse.app.core.ads

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.BaseAdView
import com.google.android.gms.ads.LoadAdError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
        @Implementation fun destroy() { awake = false; gone++ }
        companion object { var asked = 0; var awake = false; var gone = 0 }
    }

    private val clock = bannerClock
    @Before fun start() { Counting.asked = 0; Counting.gone = 0; assertEquals("a real minute in the app", 60_000L, askAgainMs); askAgainMs = 1200L; bannerClock = { System.nanoTime() / 1_000_000 } }
    @After fun end() { askAgainMs = 60_000L; bannerClock = clock }
    private fun find(v: View): AdView? = v as? AdView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
    /** the frame around the ad, and the frame of the page that came last (the lower one here) */
    private fun box(ad: View) = ad.parent
    private fun homeBox(a: ComponentActivity): View { val all = ArrayList<View>(); fun walk(v: View) { if (v.javaClass == android.widget.FrameLayout::class.java && (v.parent?.javaClass?.name ?: "").contains("ViewFactoryHolder")) all += v; (v as? ViewGroup)?.let { g -> (0 until g.childCount).forEach { walk(g.getChildAt(it)) } } }; walk(a.window.decorView); assertEquals(2, all.size); return all.last() }
    private fun pass(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS); Thread.sleep(5) } }
    private val none = LoadAdError(3, "No fill.", "com.google.android.gms.ads", null, null)

    @Test fun asksAgainAndKeepsAnAd() {
        assumeTrue(System.getenv("UI_TEST") == "1")
        val told = ArrayList<Boolean>(); val page = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        page.get().setContent { Column { FeedBanner(onLoaded = { told += it }) } }; pass(1500)
        val ad = find(page.get().window.decorView)!!
        assertEquals("one request when the page opens", 1, Counting.asked); assertTrue(Counting.awake); assertFalse(bannerThere(page.get()))
        // no ad: nothing is shown and it asks again, as often as needed. The first answer was slow (longer than the wait): at once.
        ad.adListener.onAdFailedToLoad(none); pass(250); assertEquals("the wait counts from the request", 2, Counting.asked)
        ad.adListener.onAdFailedToLoad(none); pass(150); assertEquals("not too early", 2, Counting.asked); pass(500); assertEquals("the second try after half the time", 3, Counting.asked)
        // from the third miss on it waits the whole time
        ad.adListener.onAdFailedToLoad(none); pass(550); assertEquals("only one request for each answer, and not after half the time any more", 3, Counting.asked); pass(1000); assertEquals(4, Counting.asked)
        pass(1300); assertEquals("no answer yet: no second request", 4, Counting.asked); assertEquals(emptyList<Boolean>(), told)
        // the app is not in front: it waits
        page.pause().stop(); ad.adListener.onAdFailedToLoad(none); pass(1500); assertFalse(Counting.awake); assertEquals("no request from behind", 4, Counting.asked)
        page.restart().start().resume(); pass(300); assertEquals("back in front", 5, Counting.asked); assertTrue(Counting.awake)
        // the ad is there; when the next one does not come it stays, and nothing is asked twice (the library renews an ad that can be seen)
        ad.adListener.onAdLoaded(); pass(300); assertEquals(listOf(true), told); assertTrue(bannerThere(page.get()))
        ad.adListener.onAdFailedToLoad(none); pass(1500); assertEquals("the room for the ad stays", listOf(true), told); assertEquals(5, Counting.asked)
        page.pause().stop().destroy(); assertFalse(Counting.awake); assertEquals("thrown away with the app", 1, Counting.gone); assertFalse(bannerThere(page.get()))
    }

    /** Europe: the banner waits until the person has answered the question about ads, then it asks at once. */
    @Test fun inEuropeItWaitsForTheAnswer() {
        assumeTrue(System.getenv("UI_TEST") == "1")
        AdConsent.forget(); AdConsent.put(europe = true)
        try {
            val page = Robolectric.buildActivity(ComponentActivity::class.java).setup(); page.get().setContent { Column { FeedBanner() } }; pass(1500)
            assertEquals("nothing before the answer", 0, Counting.asked); pass(1500); assertEquals(0, Counting.asked)
            AdConsent.put(allowed = true); pass(400); assertEquals("at once after it", 1, Counting.asked)
            val ad = find(page.get().window.decorView)!!; ad.adListener.onAdFailedToLoad(none); pass(900); assertEquals("and then as everywhere", 2, Counting.asked); page.pause().stop().destroy()
        } finally { AdConsent.forget() }
    }

    /** Home and My World show the same ad; before, going to Home and back threw it away. */
    @Test fun theAdStaysWhenThePageChanges() {
        assumeTrue(System.getenv("UI_TEST") == "1")
        val where = mutableStateOf("world"); val second = mutableStateOf(true); val told = ArrayList<String>(); val page = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var worldH = -1; var homeH = -1
        page.get().setContent { when (where.value) {
            "world" -> Column(Modifier.onSizeChanged { worldH = it.height }) { FeedBanner(onLoaded = { told += "world $it" }) }
            "home" -> Column(Modifier.onSizeChanged { homeH = it.height }) { FeedBanner() }
            "both" -> Column { Column(Modifier.onSizeChanged { worldH = it.height }) { FeedBanner() }; if (second.value) Column(Modifier.onSizeChanged { homeH = it.height }) { FeedBanner() } }
        } }
        pass(400); val ad = find(page.get().window.decorView)!!; assertEquals("no ad takes no room", 0, worldH)
        ad.adListener.onAdLoaded(); pass(300); val tall = worldH; assertTrue("room for the ad: $tall", tall >= 50); assertEquals(listOf("world true"), told)
        where.value = "home"; pass(400); assertSame("the same ad on Home", ad, find(page.get().window.decorView)); assertEquals(tall, homeH); assertTrue(Counting.awake)
        where.value = "camera"; pass(400); assertFalse("nobody sees it: it rests", Counting.awake); assertEquals(null, find(page.get().window.decorView))
        where.value = "world"; pass(400); assertSame(ad, find(page.get().window.decorView)); assertTrue(Counting.awake); assertEquals(listOf("world true", "world true"), told)
        // two pages for a moment, and back to the first one before the change is over: it gets the ad back
        where.value = "both"; pass(400); assertEquals("both pages keep their shape", tall to tall, worldH to homeH); assertTrue(Counting.awake); assertTrue("the page that came last", box(ad) === homeBox(page.get()))
        second.value = false; pass(400); assertSame(ad, find(page.get().window.decorView)); assertTrue(Counting.awake); assertEquals(tall, worldH)
        where.value = "home"; pass(400); assertSame(ad, find(page.get().window.decorView)); assertTrue(Counting.awake)
        assertEquals("never asked again, never thrown away", 1 to 0, Counting.asked to Counting.gone)
        page.pause().stop().destroy(); assertEquals(1, Counting.gone)
    }

    /** Somebody who goes from page to page all the time must not wait for ever. */
    @Test fun changingThePageDoesNotStartTheWaitAgain() {
        assumeTrue(System.getenv("UI_TEST") == "1")
        val home = mutableStateOf(false); val page = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        page.get().setContent { if (home.value) Column { FeedBanner() } else Column { FeedBanner() } }; pass(300)
        find(page.get().window.decorView)!!.adListener.onAdFailedToLoad(none); assertEquals(1, Counting.asked)
        repeat(4) { home.value = !home.value; pass(200) }; assertEquals("asked again although the page changed four times", 2, Counting.asked)
        page.pause().stop().destroy()
    }
}
