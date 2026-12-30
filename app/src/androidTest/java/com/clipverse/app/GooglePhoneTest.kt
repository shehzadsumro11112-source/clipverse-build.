package com.clipverse.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.feature.auth.GoogleProof
import com.clipverse.app.feature.auth.GoogleSignInHelper
import com.clipverse.app.feature.auth.GoogleWay
import com.clipverse.app.feature.auth.GoogleWays
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Continue with Google" on a real Android with Google Play services and no account on the phone: does a window of Google come, how soon, and is the
 * button free again when it is closed? The file .github/emu-before.sh (not there by default) can switch parts of Android off that are missing on some phones,
 * before the app starts (later it would kill the app):  adb root; sleep 5; adb wait-for-device
 *   adb shell pm disable com.google.android.gms/.auth.api.credentials.credman.service.GoogleIdService     (Google's part of the system's sign-in)
 *   adb shell pm disable com.android.credentialmanager                                                      (the system's sign-in page)
 * The lines are in the log (ANIMTEST).
 */
@RunWith(AndroidJUnit4::class)
class GooglePhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val ui = UiDevice.getInstance(ins)
    private val real = GoogleSignInHelper.open; private val maker = GoogleSignInHelper.maker
    private fun say(t: String) { Log.i("ANIMTEST", "google ${Build.VERSION.SDK_INT}: $t") }
    private fun sh(c: String): String = ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(c)).bufferedReader().readText().trim()
    private fun top() = sh("dumpsys activity activities").lines().firstOrNull { "ResumedActivity" in it }?.trim()?.substringAfter("u0 ")?.substringBefore(" t").orEmpty()

    @After fun back() { GoogleSignInHelper.open = real; GoogleSignInHelper.maker = maker }

    private fun page() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue("the app is there", ui.wait(Until.hasObject(By.text("My Verse")), 60_000)); Thread.sleep(3000)
        // a phone that lost a part of Google says so in a window of its own
        ui.findObject(By.text("Close app"))?.click(); ui.wait(Until.findObject(By.text("My Verse")), 20_000)!!.click(); assertTrue("the guest page", ui.wait(Until.hasObject(By.text("Continue with Google")), 30_000)); Thread.sleep(1500)
    }

    /** Taps the button and waits for a window that is not ours. Returns its page and the milliseconds, or "" when none came. */
    private fun tap(what: String, name: String = "Continue with Google", most: Long = 45_000): String {
        val said = LinkedHashSet<String>(); val t = SystemClock.elapsedRealtime(); ui.findObject(By.text(name)).click(); var w = ""
        while (SystemClock.elapsedRealtime() - t < most) {
            for (x in listOf("Opening Google…", "One moment…", "Signing you in…")) if (ui.hasObject(By.text(x))) said += x
            val p = ui.currentPackageName.orEmpty(); if (p != ctx.packageName && p.isNotEmpty() && p != "com.android.systemui") { w = top().ifEmpty { p }; break }
            if (said.isNotEmpty() && ui.hasObject(By.textContains("does not work on this phone"))) break
            Thread.sleep(120)
        }
        val ms = SystemClock.elapsedRealtime() - t; Thread.sleep(4500)
        val texts = runCatching { ui.findObjects(By.pkg(ui.currentPackageName.orEmpty())).mapNotNull { it.text ?: it.contentDescription }.filter { it.isNotBlank() }.distinct().take(8) }.getOrDefault(emptyList())
        say("$what: ${if (w.isEmpty()) "NO WINDOW" else "window $w"} after $ms ms; the button said $said; then ${top()} $texts"); return w
    }

    /** closes Google's window like a person does; the page is ours again and the button can be tapped */
    private fun close(what: String) {
        for (i in 1..6) { if (ui.currentPackageName == ctx.packageName && ui.hasObject(By.text("Continue with Google"))) break; ui.pressBack(); Thread.sleep(1500) }
        val free = ui.wait(Until.hasObject(By.text("Continue with Google")), 25_000) != null && ui.hasObject(By.text("Continue with Google")); val err = ui.findObject(By.textContains("does not work on this phone"))?.text
        say("$what closed: button free=$free, other way offered=${ui.hasObject(By.textContains("Try another way"))}, error=$err"); assertTrue("$what: the button is free again", free)
    }
    private fun forget() = ctx.getSharedPreferences("cv_join", Context.MODE_PRIVATE).edit().remove("google_way").remove("google_silent").commit()

    @Test fun aWindowAlwaysComes() {
        say("switched off before: ${sh("pm list packages -d").replace("package:", "").replace("\n", " ")} ${sh("dumpsys package com.google.android.gms").lines().dropWhile { "disabledComponents" !in it }.drop(1).takeWhile { "." in it && "Components" !in it }.map { it.trim() }.filter { "credman" in it }}")
        say("${Build.MANUFACTURER} ${Build.MODEL}, Play services ${runCatching { ctx.packageManager.getPackageInfo("com.google.android.gms", 0).versionName }.getOrNull()}")
        val bad = ArrayList<String>()
        fun safe(what: String, run: () -> Unit) = try { run() } catch (e: Throwable) { bad += what; say("$what: TROUBLE $e; ${top()} ${ui.findObjects(By.textContains(" ")).mapNotNull { it.text }.take(6)}"); for (i in 1..4) ui.pressBack() }
        fun check(what: String, before: () -> Unit) { safe(what) { forget(); before(); page(); if (tap(what).isEmpty()) bad += what; close(what) }; GoogleSignInHelper.open = real }
        check("usual phone") { GoogleSignInHelper.maker = "Google" }
        check("Xiaomi") { GoogleSignInHelper.maker = "Xiaomi" }
        // after closing: the other way
        safe("another way") { if (ui.hasObject(By.textContains("Try another way"))) { if (tap("another way", "Google's window did not open? Try another way").isEmpty()) bad += "another way"; close("another way") } }
        check("silent system window") { GoogleSignInHelper.maker = "Google"; GoogleSignInHelper.open = { a: ComponentActivity, w: GoogleWay -> if (w == GoogleWay.SYSTEM) GoogleWays.watched<GoogleProof>(6000, { a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }) { awaitCancellation() } else real(a, w) } }
        // a way out while nothing comes
        forget(); GoogleSignInHelper.open = { _, _ -> awaitCancellation() }; page(); ui.findObject(By.text("Continue with Google")).click(); assertTrue(ui.wait(Until.hasObject(By.text("Opening Google…")), 5000)); ui.findObject(By.desc("Cancel")).click(); assertTrue("cancelled", ui.wait(Until.hasObject(By.text("Continue with Google")), 5000)); assertFalse(ui.hasObject(By.textContains("does not work")))
        say("DONE, without a window: $bad"); assertTrue("a window came every time, but not for: $bad", bad.isEmpty())
    }
}
