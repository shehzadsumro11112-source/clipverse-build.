package com.clipverse.app.core.ads

import android.app.Activity
import android.content.Context
import android.telephony.TelephonyManager
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.clipverse.app.BuildConfig
import com.clipverse.app.feature.join.Gift
import com.clipverse.app.feature.join.JoinDoor
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentInformation.ConsentStatus
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.TimeZone

/**
 * Permission for ads in Europe (the EEA, the United Kingdom, Switzerland): everybody there is asked BEFORE the first ad. Google's own message asks
 * (it is written in AdMob > Privacy & messaging); this object asks Google at every start whether it is needed, shows it and holds the ads back until
 * the person has answered. Yes and no are both fine: Google then shows ads that fit the answer.
 *
 * Everywhere else nothing changes and nothing waits: a phone outside Europe asks for ads at once, also when Google's answer is slow or never comes.
 * As long as no message is published in AdMob, Google answers "no form(s) configured", and ads go on as before, in Europe too (tried on 29 Dec 2026).
 * Settings > "Ad privacy choices" changes the answer later (Google wants that; the line is only there for people who were asked).
 */
object AdConsent {
    private const val TAG = "AdConsent"

    /** Google's message is on the screen: videos wait, and no other question comes */
    var open by mutableStateOf(false)
        private set
    /** ads may be asked for. Turns true when a person in Europe has answered: who had to wait (the banner) asks then. */
    var allowed by mutableStateOf(false)
        private set
    /** this person can change the answer in Settings */
    var canChange by mutableStateOf(false)
        private set

    private var info: ConsentInformation? = null
    private var europe: Boolean? = null
    private var coming = false
    private val waiting = ArrayList<() -> Unit>()

    /** [can] = Google says ads may be asked for; [status] = what Google knows about this person; [europe] = the phone says it is there */
    internal fun may(can: Boolean, status: Int, europe: Boolean): Boolean = when {
        can -> true                                          // has answered, or nobody has to be asked here
        status == ConsentStatus.REQUIRED -> false            // Google says: ask first
        else -> !europe                                      // no word from Google yet: only Europe waits for it
    }

    private val lands = ("AT BE BG HR CY CZ DK EE FI FR DE GR HU IE IT LV LT LU MT NL PL PT RO SK SI ES SE IS LI NO GB CH " +
        "AX GF GP MQ RE YT MF GI GG JE IM").split(' ').toSet()
    private val zones = setOf("Atlantic/Reykjavik", "Atlantic/Canary", "Atlantic/Madeira", "Atlantic/Azores", "Asia/Nicosia", "Asia/Famagusta", "Arctic/Longyearbyen", "Africa/Ceuta",
        "Indian/Reunion", "Indian/Mayotte", "America/Guadeloupe", "America/Martinique", "America/Cayenne")

    /** [network], [sim], [language] = countries in two letters. The language of the phone counts only without a SIM: "English (UK)" is common in Pakistan. */
    internal fun inEurope(network: String, sim: String, language: String, zone: String): Boolean =
        network.ifBlank { sim }.ifBlank { language }.uppercase(Locale.US) in lands || zone.startsWith("Europe/") || zone in zones

    private fun look(ctx: Context): Boolean = europe ?: runCatching {
        val t = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        inEurope(t?.networkCountryIso.orEmpty(), t?.simCountryIso.orEmpty(), Locale.getDefault().country, TimeZone.getDefault().id)
    }.getOrDefault(false).also { europe = it }

    /** May ads be asked for now? Every ad of the app asks here first. */
    fun mayAsk(ctx: Context): Boolean { val i = info; return may(i?.canRequestAds() == true, i?.consentStatus ?: ConsentStatus.UNKNOWN, look(ctx)) }

    /** Runs [then] as soon as ads may be asked for: at once outside Europe. */
    fun whenAllowed(ctx: Context, then: () -> Unit) { if (mayAsk(ctx)) then() else waiting += then }

    /** At every start of the app. [test] = "eu" pretends to be in Europe (only versions for testing). */
    fun start(activity: ComponentActivity, test: String? = null) {
        if (BuildConfig.ADMOB_BANNER_ID.isBlank() && BuildConfig.ADMOB_INTERSTITIAL_ID.isBlank()) return      // a build without ads asks nobody
        runCatching {
            val i = UserMessagingPlatform.getConsentInformation(activity.applicationContext); info = i
            val params = ConsentRequestParameters.Builder()
            if (BuildConfig.DEBUG && test == "eu") {
                europe = true; i.reset()
                params.setConsentDebugSettings(ConsentDebugSettings.Builder(activity).setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA).build())
            }
            tries = 0
            request(activity, params.build())
            changed("start")                                 // the answer of the last time counts at once
        }.onFailure { Log.w(TAG, "start", it) }
    }

    private fun request(a: ComponentActivity, p: ConsentRequestParameters) {
        info?.requestConsentInfoUpdate(a, p, { changed("answer"); ask(a) { again(a, p) } }, { e -> changed("no answer: ${e.errorCode} ${e.message}"); again(a, p) })
    }

    private var tries = 0

    /** Google has to answer within 10 seconds, and a slow phone or a slow net can miss that at the start. In Europe no ad comes without the answer: it is asked again, three times at most. */
    private fun again(a: ComponentActivity, p: ConsentRequestParameters) {
        if (!look(a) || ++tries > 3) return
        a.lifecycleScope.launch { delay(15_000L * tries * tries); if (!open && !coming) request(a, p) }
    }

    /** Google's message, when it is needed. Nobody is asked while there are no ads for him anyway (days that an older version promised): then at a later start. */
    private fun ask(a: ComponentActivity, failed: () -> Unit) {
        val i = info ?: return
        if (i.consentStatus != ConsentStatus.REQUIRED || !i.isConsentFormAvailable || open || coming || Gift.adFree()) return
        coming = true
        UserMessagingPlatform.loadConsentForm(a, { form ->
            a.lifecycleScope.launch {
                try {
                    snapshotFlow { JoinDoor.ask == null && !JoinDoor.welcoming }.first { it }      // not over the sheet of somebody who is joining
                    a.lifecycle.withResumed { open = true; form.show(a) { e -> open = false; changed(if (e == null) "answered" else "not shown: ${e.message}") } }
                } finally { coming = false }
            }
        }, { e -> coming = false; Log.w(TAG, "no message: ${e.errorCode} ${e.message}"); failed() })
    }

    /** Settings > Ad privacy choices */
    fun change(activity: Activity) = UserMessagingPlatform.showPrivacyOptionsForm(activity) { e ->
        if (e != null) { Log.w(TAG, "choices: ${e.message}"); Toast.makeText(activity, "Could not open it. Check your internet and try again.", Toast.LENGTH_LONG).show() }
        changed("choices")
    }

    private fun changed(why: String) {
        val i = info ?: return
        canChange = i.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        allowed = may(i.canRequestAds(), i.consentStatus, europe == true)
        Log.i(TAG, "$why: status ${i.consentStatus}, ads $allowed, choices $canChange")
        if (allowed) { val l = waiting.toList(); waiting.clear(); l.forEach { it() } }
    }

    /** for tests */
    internal fun put(allowed: Boolean? = null, canChange: Boolean? = null, open: Boolean? = null, europe: Boolean? = this.europe) {
        this.europe = europe; allowed?.let { this.allowed = it; if (it) { this.europe = false; val l = waiting.toList(); waiting.clear(); l.forEach { f -> f() } } }; canChange?.let { this.canChange = it }; open?.let { this.open = it }
    }
    internal fun forget() { info = null; europe = null; coming = false; waiting.clear(); open = false; allowed = false; canChange = false }
}
