package com.clipverse.app.core

import android.os.SystemClock
import com.clipverse.app.core.ads.ExportAd
import com.clipverse.app.core.util.VideoUrls
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class AdsAndFeedTest {
    @After fun reset() { VideoUrls.quality = "auto" }

    /** 10 s shared by both export ads; only waiting counts, watching an ad does not. */
    @Test fun exportAdBudgetIsSharedAndCountsOnlyWaiting() {
        val b = ExportAd.Budget(ExportAd.WAIT_BUDGET_MS)
        b.startWait()
        ShadowSystemClock.advanceBy(Duration.ofMillis(6_000))   // ad 1 needed 6 s to arrive
        b.stopWait()
        assertEquals(4_000L, b.left())
        ShadowSystemClock.advanceBy(Duration.ofMillis(30_000))  // the person watches ad 1 for 30 s: not counted
        assertEquals(4_000L, b.left())
        b.startWait()
        ShadowSystemClock.advanceBy(Duration.ofMillis(5_000))   // ad 2 never arrives
        assertTrue(b.left() <= 0)                               // -> skipped, export starts
    }

    @Test fun cloudflareVideoFallsBackToOracle() {
        val r2 = "https://pub-abc.r2.dev/videos/UID123/1766212345678-a1b2c3d4e5f6.mp4"
        val c = VideoUrls.candidates(r2)
        assertEquals(r2, c[0])
        assertEquals("https://clipverse.duckdns.org/uploads/videos/1766212345678-a1b2c3d4e5f6.mp4", c[1])
        assertTrue(c[2].startsWith("https://res.cloudinary.com/"))
    }

    @Test fun oldOracleVideoStillWorks() {
        val c = VideoUrls.candidates("http://1.2.3.4/uploads/videos/abc.mp4")
        assertTrue(c[0].contains("cloudinary") && c[1] == "https://clipverse.duckdns.org/uploads/videos/abc.mp4")
    }

    @Test fun videoQualityChangesWhichSizeIsTriedFirst() {
        val bunny = "https://video.clipverse.click/0123456789abcdef0123456789abcdef/play_720p.mp4"
        assertTrue(VideoUrls.candidates(bunny)[0].endsWith("play_360p.mp4"))   // Auto: fast start
        VideoUrls.quality = "720"
        assertTrue(VideoUrls.candidates(bunny)[0].endsWith("play_720p.mp4"))
        VideoUrls.quality = "480"
        assertTrue(VideoUrls.candidates(bunny)[0].endsWith("play_480p.mp4"))
        val mux = "https://stream.mux.com/AbCdEf123/highest.mp4"
        assertTrue(VideoUrls.candidates(mux)[0].endsWith("/480p.mp4"))
    }
}
