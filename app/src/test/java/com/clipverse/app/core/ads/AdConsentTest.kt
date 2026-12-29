package com.clipverse.app.core.ads

import android.app.Activity
import android.content.Context
import com.clipverse.app.core.push.InstallNote
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentInformation.ConsentStatus.NOT_REQUIRED
import com.google.android.ump.ConsentInformation.ConsentStatus.OBTAINED
import com.google.android.ump.ConsentInformation.ConsentStatus.REQUIRED
import com.google.android.ump.ConsentInformation.ConsentStatus.UNKNOWN
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Europe: no ad is asked for before the person was asked. Everywhere else nothing waits. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [AdConsentTest.Loads::class], instrumentedPackages = ["com.google.android.gms.ads.interstitial"])
class AdConsentTest {
    @Implements(InterstitialAd::class)
    class Loads { companion object { var n = 0; @JvmStatic @Implementation fun load(c: Context, id: String, r: AdRequest, back: InterstitialAdLoadCallback) { n++ } } }

    @Before fun start() { AdConsent.forget(); Loads.n = 0 }
    @After fun end() = AdConsent.forget()

    @Test fun whoHasToBeAskedFirst() {
        // outside Europe ads never wait, also when Google does not answer
        assertTrue(AdConsent.may(false, UNKNOWN, europe = false)); assertTrue(AdConsent.may(true, NOT_REQUIRED, europe = false))
        // in Europe: not before Google has answered, not before the person has answered; then yes, whatever the answer was
        assertFalse(AdConsent.may(false, UNKNOWN, europe = true)); assertFalse(AdConsent.may(false, REQUIRED, europe = true)); assertTrue(AdConsent.may(true, OBTAINED, europe = true))
        // Google knows better than the phone: somebody from Pakistan on a visit in Greece is asked too
        assertFalse(AdConsent.may(false, REQUIRED, europe = false)); assertTrue(AdConsent.may(true, NOT_REQUIRED, europe = true))
    }

    @Test fun whichPhonesAreInEurope() {
        assertFalse("Pakistan with English (UK) as the language", AdConsent.inEurope("pk", "pk", "GB", "Asia/Karachi")); assertFalse(AdConsent.inEurope("", "pk", "GB", "Asia/Karachi"))
        assertFalse(AdConsent.inEurope("us", "", "US", "America/New_York")); assertFalse(AdConsent.inEurope("in", "in", "IN", "Asia/Kolkata")); assertFalse(AdConsent.inEurope("", "", "US", "GMT"))
        assertTrue(AdConsent.inEurope("gr", "gr", "GR", "Europe/Athens")); assertTrue(AdConsent.inEurope("gb", "pk", "PK", "Europe/London")); assertTrue(AdConsent.inEurope("ch", "", "DE", "Europe/Zurich"))
        assertTrue("a tablet without a SIM", AdConsent.inEurope("", "", "DE", "Europe/Berlin")); assertTrue(AdConsent.inEurope("pk", "pk", "PK", "Europe/Athens")); assertTrue(AdConsent.inEurope("", "", "ES", "Atlantic/Canary"))
    }

    @Test fun inEuropeNoAdIsAskedForBeforeTheAnswer() {
        val page: Activity = Robolectric.buildActivity(Activity::class.java).setup().get(); AdConsent.put(europe = true); var started = 0; var exported = 0
        AdConsent.whenAllowed(page) { started++ }; ExportAd.preload(page); ExportAd.preloadOne(page); FeedAds.preload(page)
        assertEquals("the ads library is not started", 0, started); assertEquals("nothing was asked for", 0, Loads.n)
        // the video of this person is exported at once, nobody waits for ads that cannot come
        ExportAd.showThen(page) { exported++ }; assertEquals(1, exported); assertFalse(ExportAd.isShowing); assertEquals(0, Loads.n)
        // the person answers
        AdConsent.put(allowed = true); assertEquals(1, started); ExportAd.preload(page); assertEquals("both export ads", 2, Loads.n); FeedAds.preload(page); assertEquals(3, Loads.n)
        AdConsent.put(allowed = true); assertEquals("only once", 1, started)
    }

    @Test fun elsewhereTheyLoadAtOnce() {
        val page: Activity = Robolectric.buildActivity(Activity::class.java).setup().get(); AdConsent.put(europe = false); var started = 0
        AdConsent.whenAllowed(page) { started++ }; assertEquals(1, started); assertTrue(AdConsent.mayAsk(page))
    }

    @Test fun whereSomebodyCameFrom() {
        assertEquals("facebook", InstallNote.source("utm_source=facebook&utm_medium=install_page&utm_campaign=install")); assertEquals("whatsapp", InstallNote.source("utm_source=WhatsApp"))
        assertEquals("catch", InstallNote.source("utm_source=catch&utm_medium=link&cv_c=aB3xY7k2")); assertEquals("clipverse.click", InstallNote.source("utm_source=clipverse.click&utm_medium=install_page"))
        assertEquals("found in Google Play", "", InstallNote.source("utm_source=google-play&utm_medium=organic")); assertEquals("", InstallNote.source("utm_source=(not%20set)&utm_medium=(not%20set)")); assertEquals("", InstallNote.source(null)); assertEquals("", InstallNote.source(""))
        assertEquals("google-ads", InstallNote.source("gclid=abc123&utm_source=google")); assertEquals(24, InstallNote.source("utm_source=" + "x".repeat(60)).length)
    }
}
