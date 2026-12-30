package com.clipverse.app.feature.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialOption
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.clipverse.app.core.util.findActivity
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What Google gives for the login: one of the two is enough for Firebase. */
class GoogleProof(val idToken: String?, val accessToken: String?)

/** The ways to Google's sign-in window. For the person they look alike; where one does not work, another one does. */
enum class GoogleWay(val sign: Char) {
    /** the window of Android itself (Credential Manager). On some phones it never comes, and nobody says so. */
    SYSTEM('S'),
    /** the older window of Google Play services: it needs nothing from the maker of the phone. When Google switches it off one day, the others go on. */
    CLASSIC('C'),
    /** the window "ClipVerse wants to know your name and e-mail", also from Play services */
    TOKEN('T')
}

/** the person closed Google's window */
class GoogleClosed : Exception("closed")
/** no window came */
class GoogleSilent : Exception("no window")
/** no way worked. [codes] = what every way said, for the developer; [best] = the reason that helps the person most */
class GoogleFailed(val codes: String, val best: Exception?) : Exception(codes)

/** The rules, without any window (tested in GoogleWaysTest). */
internal object GoogleWays {
    /** HyperOS / MIUI: the system's window stays away without a word (the owner's phone, 30 December 2026; the same is told about other apps) */
    private val SILENT_PHONES = setOf("xiaomi", "redmi", "poco", "blackshark")

    /** The order for this phone: first what worked here before, last what stayed silent. [after] = "try another way": the one behind it begins. */
    fun order(maker: String, worked: GoogleWay? = null, silent: GoogleWay? = null, after: GoogleWay? = null): List<GoogleWay> {
        var l = if (maker.trim().lowercase() in SILENT_PHONES) listOf(GoogleWay.CLASSIC, GoogleWay.TOKEN, GoogleWay.SYSTEM) else listOf(GoogleWay.SYSTEM, GoogleWay.CLASSIC, GoogleWay.TOKEN)
        if (silent != null) l = l - silent + silent
        if (worked != null && worked != silent) l = listOf(worked) + (l - worked)
        if (after != null) { val i = l.indexOf(after) + 1; l = l.drop(i) + l.take(i) }
        return l
    }

    private const val STEP = 200L

    /** Runs [open], and gives up when for [ms] nothing stood in front of the app ([alone]) and no answer came: then there is no window to wait for. */
    suspend fun <T> watched(ms: Long, alone: () -> Boolean, open: suspend () -> T): T = coroutineScope {
        val work = async { try { Result.success(open()) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Result.failure(e) } }
        val guard = async { var t = 0L; while (t < ms) { delay(STEP); t = if (alone()) t + STEP else 0L } }
        select {
            work.onAwait { guard.cancel(); it.getOrThrow() }
            guard.onAwait { throw GoogleSilent() }
        }
    }

    /** One way after the other. Only three things end it: it worked, the person closed the window, or there is no internet. */
    suspend fun run(ways: List<GoogleWay>, silent: (GoogleWay) -> Unit = {}, open: suspend (GoogleWay) -> GoogleProof): Pair<GoogleWay, GoogleProof> {
        val codes = ArrayList<String>(); var best: Exception? = null
        for (w in ways) {
            try { return w to open(w) } catch (e: CancellationException) { throw e } catch (e: GoogleClosed) { throw e } catch (e: Exception) {
                codes += "${w.sign}-${code(e)}"; if (e is GoogleSilent) silent(w)
                if (best == null || rank(e) > rank(best)) best = e
                if (noNet(e)) break
            }
        }
        throw GoogleFailed(codes.joinToString(" "), best)
    }

    fun noNet(e: Exception) = (e as? ApiException)?.statusCode == CommonStatusCodes.NETWORK_ERROR || e is GetCredentialException && e.message.orEmpty().let { "[7]" in it || "network" in it.lowercase() }
    private fun rank(e: Exception) = when { noNet(e) -> 3; e is NoCredentialException -> 1; e is GoogleSilent -> 0; else -> 2 }
    fun code(e: Exception): String = when (e) {
        is GoogleSilent -> "silent"
        is ApiException -> e.statusCode.toString()
        is NoCredentialException -> "none"
        is GetCredentialException -> Regex("\\[(\\d+)]").find(e.message.orEmpty())?.groupValues?.get(1) ?: e.type.substringAfterLast('.').removePrefix("TYPE_").take(24)
        else -> e.javaClass.simpleName.take(24)
    }

    /** "Cancelled" is not always the person: Google also says it when it could not go on, and nobody closes a window that stood there for less than a second ([ms], 0 = there was none). */
    fun byHand(message: String?, ms: Long): Boolean = ms > 900 && message.orEmpty().lowercase().let { "[16]" !in it && "reauth" !in it && "blocked" !in it }
}

/**
 * Opens Google's sign-in window and returns what Firebase needs for the login.
 *
 * The app's SHA-1 has to be known in Firebase (Project settings > your Android app > Add fingerprint), for the Play Store copy the one
 * of the "App signing key". See README.
 */
object GoogleSignInHelper {
    /** The "Web client" id of the Firebase project (public, taken from google-services.json, client_type 3). */
    const val WEB_CLIENT_ID = "135900373061-0fs3fmucppk366eu0cqlqo2lii7r3ivl.apps.googleusercontent.com"
    private const val TAG = "GoogleSignIn"

    /** the way that was opened last ("try another way" begins behind it) */
    private var last: GoogleWay? = null
    /** Two pages can have this button: the newest tap counts. */
    private var turn: Job? = null
    /** Tests: another phone, other ways. */
    internal var maker: String = Build.MANUFACTURER.orEmpty()
    internal var open: suspend (ComponentActivity, GoogleWay) -> GoogleProof = ::openWindow

    /** [another] = the window that came last was no help. [say] gets the words for the button. */
    suspend fun signIn(context: Context, another: Boolean = false, say: (String) -> Unit = {}): GoogleProof {
        val a = findActivity(context) as? ComponentActivity ?: throw GoogleFailed("page", null)
        val me = currentCoroutineContext()[Job]; turn?.takeIf { it != me }?.cancel(); turn = me
        val p = a.getSharedPreferences("cv_join", Context.MODE_PRIVATE)
        fun way(k: String) = p.getString(k, null)?.let { n -> GoogleWay.entries.firstOrNull { it.name == n } }
        val ways = GoogleWays.order(maker, way("google_way"), way("google_silent"), last.takeIf { another })
        val (w, proof) = try {
            GoogleWays.run(ways, silent = { p.edit().putString("google_silent", it.name).apply() }) { w ->
                Log.i(TAG, "opening ${w.name}"); say(if (w == ways.first()) "Opening Google…" else "One moment…"); last = w
                try { open(a, w) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "${w.name}: ${GoogleWays.code(e)} ${e.message}"); throw e }
            }
        } finally { if (turn == me) turn = null }
        Log.i(TAG, "${w.name} worked")
        p.edit().putString("google_way", w.name).apply { if (way("google_silent") == w) remove("google_silent") }.apply()
        return proof
    }

    /** Does anything stand in front of the app, and how long did the last window stand there? */
    private class Front(private val a: ComponentActivity) : LifecycleEventObserver {
        private var from = 0L; private var to = 0L
        /** milliseconds of the last window, 0 = there was none */
        val ms get() = if (from == 0L) 0L else (if (to >= from) to else SystemClock.elapsedRealtime()) - from
        fun alone() = a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        override fun onStateChanged(source: androidx.lifecycle.LifecycleOwner, event: Lifecycle.Event) { val t = SystemClock.elapsedRealtime(); if (event == Lifecycle.Event.ON_PAUSE) from = t else if (event == Lifecycle.Event.ON_RESUME && from > 0) to = t }
    }

    private suspend fun openWindow(a: ComponentActivity, w: GoogleWay): GoogleProof {
        val front = Front(a); a.lifecycle.addObserver(front)
        try {
            return when (w) {
                GoogleWay.SYSTEM -> system(a, front)
                GoogleWay.CLASSIC -> GoogleWays.watched(7000, front::alone) { classic(a, front) }
                GoogleWay.TOKEN -> GoogleWays.watched(9000, front::alone) { token(a, front) }
            }
        } finally { a.lifecycle.removeObserver(front) }
    }

    private suspend fun system(a: ComponentActivity, front: Front): GoogleProof {
        val manager = CredentialManager.create(a)
        suspend fun ask(o: CredentialOption): GoogleProof {
            val c = GoogleWays.watched(6000, front::alone) { manager.getCredential(a, GetCredentialRequest.Builder().addCredentialOption(o).build()).credential }
            if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) return GoogleProof(GoogleIdTokenCredential.createFrom(c.data).idToken, null)
            throw IllegalStateException("credential ${c.type}")
        }
        fun byHand(e: GetCredentialCancellationException) = GoogleWays.byHand(e.message, front.ms)
        return try {
            // the quick picker: the accounts that are on the phone
            ask(GetGoogleIdOption.Builder().setFilterByAuthorizedAccounts(false).setServerClientId(WEB_CLIENT_ID).build())
        } catch (e: GetCredentialException) {
            if (e is GetCredentialCancellationException && byHand(e)) throw GoogleClosed()
            // any other trouble (no saved account, old Play services): the full "Sign in with Google" window, where an account can be added
            try { ask(GetSignInWithGoogleOption.Builder(WEB_CLIENT_ID).build()) } catch (f: GetCredentialCancellationException) { throw if (byHand(f)) GoogleClosed() else f }
        }
    }

    private suspend fun classic(a: ComponentActivity, front: Front): GoogleProof {
        val client = GoogleSignIn.getClient(a, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestIdToken(WEB_CLIENT_ID).requestEmail().build())
        withTimeoutOrNull(1500) { try { client.signOut().await() } catch (e: CancellationException) { throw e } catch (e: Exception) { } }      // else Google takes the last account without asking
        val back = window(a, ActivityResultContracts.StartActivityForResult()) { it.launch(client.signInIntent) }
        val who = try { GoogleSignIn.getSignedInAccountFromIntent(back.data).await() } catch (e: ApiException) {
            throw if (e.statusCode == GoogleSignInStatusCodes.SIGN_IN_CANCELLED && GoogleWays.byHand(null, front.ms)) GoogleClosed() else e
        }
        return GoogleProof(who.idToken ?: throw IllegalStateException("no token"), null)
    }

    private suspend fun token(a: ComponentActivity, front: Front): GoogleProof {
        val client = Identity.getAuthorizationClient(a as Activity)
        var r = client.authorize(AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("openid"), Scope("email"), Scope("profile"))).build()).await()
        if (r.hasResolution()) {
            val sender = (r.pendingIntent ?: throw IllegalStateException("no window")).intentSender
            val back = window(a, ActivityResultContracts.StartIntentSenderForResult()) { it.launch(IntentSenderRequest.Builder(sender).build()) }
            // without an account on the phone this window closes by itself after a moment: then the next way has to open, so it counts as closed by hand only later
            val byHand = GoogleWays.byHand(null, front.ms - 1600)
            if (back.resultCode != Activity.RESULT_OK && back.data == null) throw if (byHand) GoogleClosed() else IllegalStateException("closed by itself")
            r = try { client.getAuthorizationResultFromIntent(back.data) } catch (e: ApiException) { throw if (e.statusCode == CommonStatusCodes.CANCELED && byHand) GoogleClosed() else e }
        }
        return GoogleProof(null, r.accessToken ?: throw IllegalStateException("no token"))
    }

    private var n = 0
    /** Opens a window of another app and waits for its answer. */
    private suspend fun <I> window(a: ComponentActivity, kind: ActivityResultContract<I, ActivityResult>, launch: (ActivityResultLauncher<I>) -> Unit): ActivityResult = suspendCancellableCoroutine { c ->
        lateinit var l: ActivityResultLauncher<I>
        l = a.activityResultRegistry.register("cv_google_${n++}", kind) { r -> l.unregister(); if (c.isActive) c.resume(r) }
        c.invokeOnCancellation { a.runOnUiThread { l.unregister() } }
        try { launch(l) } catch (e: Exception) { l.unregister(); if (c.isActive) c.resumeWithException(e) }
    }
}
