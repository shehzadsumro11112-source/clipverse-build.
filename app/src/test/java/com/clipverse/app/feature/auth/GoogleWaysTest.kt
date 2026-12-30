package com.clipverse.app.feature.auth

import androidx.activity.ComponentActivity
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Status
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** "Continue with Google" may never spin for ever: every way that stays silent or fails is followed by the next one. */
@RunWith(RobolectricTestRunner::class)
class GoogleWaysTest {
    private val S = GoogleWay.SYSTEM; private val C = GoogleWay.CLASSIC; private val T = GoogleWay.TOKEN
    private val ok = GoogleProof("id", null)
    private fun api(code: Int) = ApiException(Status(code))

    @Test fun orderFollowsThePhone() {
        assertEquals(listOf(S, C, T), GoogleWays.order("samsung")); assertEquals(listOf(S, C, T), GoogleWays.order(""))
        for (m in listOf("Xiaomi", "Redmi", "POCO", " xiaomi ")) assertEquals(m, listOf(C, T, S), GoogleWays.order(m))
        assertEquals("what stayed silent comes last", listOf(C, T, S), GoogleWays.order("vivo", silent = S))
        assertEquals("what worked comes first", listOf(T, S, C), GoogleWays.order("vivo", worked = T))
        assertEquals("it worked once and is silent now", listOf(C, T, S), GoogleWays.order("vivo", worked = S, silent = S))
        assertEquals("another way", listOf(C, T, S), GoogleWays.order("vivo", after = S)); assertEquals(listOf(T, S, C), GoogleWays.order("Xiaomi", after = C)); assertEquals("after the last comes the first", listOf(C, T, S), GoogleWays.order("Xiaomi", after = S))
        for (m in listOf("vivo", "Xiaomi")) for (w in GoogleWay.entries + null) for (s in GoogleWay.entries + null) for (a in GoogleWay.entries + null) assertEquals("no way is lost", GoogleWay.entries.toSet(), GoogleWays.order(m, w, s, a).toSet())
    }

    @Test fun oneWayAfterTheOther() = runBlocking {
        val seen = ArrayList<GoogleWay>(); val quiet = ArrayList<GoogleWay>()
        val (w, p) = GoogleWays.run(listOf(S, C, T), { quiet += it }) { seen += it; when (it) { S -> throw GoogleSilent(); C -> throw api(12500); else -> ok } }
        assertEquals(T, w); assertEquals(ok, p); assertEquals(listOf(S, C, T), seen); assertEquals(listOf(S), quiet)
        // the person closed the window: nothing else opens
        seen.clear(); try { GoogleWays.run(listOf(S, C, T)) { seen += it; throw GoogleClosed() }; fail() } catch (e: GoogleClosed) { }; assertEquals(listOf(S), seen); assertNull(friendlyAuthError(GoogleClosed()))
        // no internet: the other windows would not help
        seen.clear(); try { GoogleWays.run(listOf(C, T, S)) { seen += it; throw api(7) }; fail() } catch (e: GoogleFailed) { assertEquals("No internet connection. Please check your network.", friendlyAuthError(e)) }; assertEquals(listOf(C), seen)
        // nothing works: the text sends to the e-mail and says for the developer what every way answered
        try { GoogleWays.run(listOf(S, C, T)) { when (it) { S -> throw NoCredentialException(); C -> throw api(10); else -> throw GetCredentialUnknownException("[28444] Developer console is not set up correctly.") } }; fail() }
        catch (e: GoogleFailed) { assertEquals("S-none C-10 T-28444", e.codes); assertTrue(friendlyAuthError(e)!!.let { "use your e-mail" in it && "(S-none C-10 T-28444)" in it }) }
        // stopped from outside: no further window
        seen.clear(); val j = launch { GoogleWays.run(listOf(S, C)) { seen += it; awaitCancellation() } }; delay(50); j.cancel(); j.join(); assertEquals(listOf(S), seen)
    }

    @Test fun aWindowThatNeverComesIsGivenUp() = runBlocking {
        var stopped = false; val t = System.currentTimeMillis()
        try { GoogleWays.watched(800, { true }) { try { awaitCancellation() } finally { stopped = true } }; fail() } catch (e: GoogleSilent) { }
        assertTrue("after its time", System.currentTimeMillis() - t in 700..2500); assertTrue("and really taken back, so it cannot come later", stopped)
        // a window stands in front: the person may take all the time
        val done = CompletableDeferred<String>(); var front = true; launch { delay(1500); front = false; done.complete("mail") }
        assertEquals("mail", GoogleWays.watched(600, { !front }) { done.await() })
        // it closed again without an answer
        front = true; launch { delay(500); front = false }; try { GoogleWays.watched(600, { !front }) { awaitCancellation() }; fail() } catch (e: GoogleSilent) { }
        // its own trouble comes through as it is, and its answer too
        try { GoogleWays.watched(600, { true }) { throw api(12500) }; fail() } catch (e: ApiException) { assertEquals(12500, e.statusCode) }
        assertEquals(5, GoogleWays.watched(600, { true }) { 5 })
    }

    @Test fun nobodyClosesAWindowInHalfASecond() {
        assertTrue(GoogleWays.byHand("activity is cancelled by the user.", 2500)); assertTrue(GoogleWays.byHand("[16] Cancelled by user.", 2500)); assertFalse("no window was there", GoogleWays.byHand(null, 0)); assertFalse("too quick", GoogleWays.byHand(null, 300))
        assertFalse(GoogleWays.byHand("[16] Account reauth failed.", 5000)); assertFalse(GoogleWays.byHand("[16] Caller has been temporarily blocked due to too many canceled sign-in prompts.", 5000))
    }

    /** the whole path with a page: what worked and what stayed silent is remembered on this phone, and the newest tap counts */
    @Test fun thePhoneRemembers() = runBlocking {
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get(); val p = a.getSharedPreferences("cv_join", 0); val open = GoogleSignInHelper.open; val maker = GoogleSignInHelper.maker
        val seen = ArrayList<GoogleWay>(); val said = ArrayList<String>()
        try {
            GoogleSignInHelper.maker = "vivo"; GoogleSignInHelper.open = { _, w -> seen += w; if (w == S) throw GoogleSilent() else ok }
            GoogleSignInHelper.signIn(a) { said += it }; assertEquals(listOf(S, C), seen); assertEquals(listOf("Opening Google…", "One moment…"), said); assertEquals("CLASSIC", p.getString("google_way", null)); assertEquals("SYSTEM", p.getString("google_silent", null))
            seen.clear(); GoogleSignInHelper.signIn(a); assertEquals("next time at once", listOf(C), seen)
            seen.clear(); GoogleSignInHelper.signIn(a, another = true); assertEquals("another way was asked for", listOf(T), seen)
            // Google switches the old window off one day
            seen.clear(); GoogleSignInHelper.open = { _, w -> seen += w; if (w != S) throw api(10) else ok }; GoogleSignInHelper.signIn(a); assertEquals(S, seen.last()); assertEquals(3, seen.size); assertEquals("SYSTEM", p.getString("google_way", null)); assertNull("it is not silent any more", p.getString("google_silent", null))
            // two pages have the button: the first one stops waiting when the second one is tapped
            GoogleSignInHelper.open = { _, _ -> awaitCancellation() }; var first = ""; val j = launch { try { GoogleSignInHelper.signIn(a); first = "done" } catch (e: CancellationException) { first = "stopped"; throw e } }
            delay(50); GoogleSignInHelper.open = { _, _ -> ok }; launch { GoogleSignInHelper.signIn(a) }.join(); j.join(); assertEquals("stopped", first)
        } finally { GoogleSignInHelper.open = open; GoogleSignInHelper.maker = maker }
    }
}
