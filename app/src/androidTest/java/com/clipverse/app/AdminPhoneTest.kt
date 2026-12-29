package com.clipverse.app

import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.clipverse.app.core.ads.AdConsent
import com.clipverse.app.feature.admin.AdminApi
import com.clipverse.app.feature.admin.AdminScreen
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * On a phone: an admin takes a video away and puts it back (app -> ClipVerse's own server -> database with the rules of this version, all on the
 * test computer), and the question about ads in Europe. Started by .github/admin-check.sh. Nothing here touches the real ClipVerse.
 */
@RunWith(AndroidJUnit4::class)
class AdminPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val ui = UiDevice.getInstance(ins)
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }; private val docs = "http://10.0.2.2:8080/v1/projects/${FirebaseApp.getInstance().options.projectId}/databases/(default)/documents"
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun shot(n: String) { ui.waitForIdle(1500); ui.takeScreenshot(File(dir, "admin_$n.png")) }
    private fun see(s: BySelector, sec: Int = 25): UiObject2 = ui.wait(Until.findObject(s), sec * 1000L) ?: run { shot("missing"); throw AssertionError("not on the page: $s") }
    private fun text(t: String, sec: Int = 25) = see(By.textContains(t), sec)

    /** the owner of the emulator may do everything; null = there is nothing */
    private fun db(method: String, path: String, body: String? = null): JSONObject? {
        val c = URL("$docs/$path").openConnection() as HttpURLConnection; c.requestMethod = method; c.setRequestProperty("Authorization", "Bearer owner"); c.connectTimeout = 15000; c.readTimeout = 20000
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        if (c.responseCode == 404) return null
        val t = (if (c.responseCode < 300) c.inputStream else c.errorStream).bufferedReader().readText(); assertTrue("$method $path: ${c.responseCode} $t", c.responseCode < 300); return JSONObject(t.ifBlank { "{}" })
    }
    private fun str(k: String, v: String) = "\"$k\":{\"stringValue\":\"$v\"}"
    private fun time(k: String, ms: Long) = "\"$k\":{\"timestampValue\":\"${Instant.ofEpochMilli(ms)}\"}"

    @Test fun admin() {
        FirebaseAuth.getInstance().useEmulator("10.0.2.2", 9099); FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 8080); AdminApi.base = "http://10.0.2.2:3200/admin"
        val now = System.currentTimeMillis()
        for (i in 1..8) db("POST", "videos?documentId=clip$i", "{\"fields\":{${str("url", "https://storage.googleapis.com/exoplayer-test-media-0/shortform_${1 + i % 3}.mp4")},${str("caption", "Video number $i")},${str("title", "")},${str("user", "Madni")},${str("uid", "madni1")},${str("type", "short")},\"duration\":{\"integerValue\":\"10\"},\"views\":{\"integerValue\":\"${i * 13}\"},\"likedBy\":{\"arrayValue\":{}},\"comments\":{\"arrayValue\":{}},${time("createdAt", now - i * 3_600_000L)}}}")
        db("POST", "users?documentId=madni1", "{\"fields\":{${str("name", "Madni")},${time("joined", now - 86_400_000L)}}}")
        val me = runBlocking { FirebaseAuth.getInstance().createUserWithEmailAndPassword("boss.$now@example.com", "test-1234").await().user!!.uid }
        db("PATCH", "users/$me", "{\"fields\":{${str("name", "Shehzad")},${time("joined", now - 172_800_000L)},\"admin\":{\"booleanValue\":true}}}")

        // ---- in the feed: a finger stays on the video, "Remove (admin)", why, away
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); see(By.desc("Like"), 60); Thread.sleep(6000)
        ui.findObject(By.textContains("Keep watching"))?.click(); ui.findObject(By.textContains("Don’t allow"))?.click(); Thread.sleep(1500)
        ui.swipe(ui.displayWidth / 2, ui.displayHeight / 2, ui.displayWidth / 2, ui.displayHeight / 2, 120); text("Copy link"); Thread.sleep(1200); shot("1_sheet"); text("Remove (admin)").click(); text("Remove this video?"); Thread.sleep(800); shot("2_why")
        val name = ui.findObject(By.textContains("@Madni: Video number")).text; val id = "clip" + name.takeLast(1); text("Violence or dangerous acts").click(); see(By.text("Remove")).click(); assertTrue(ui.wait(Until.gone(By.textContains("Remove this video?")), 20_000)); Thread.sleep(3000); shot("3_after")
        assertNull("$id is gone for everyone", db("GET", "videos/$id")); val kept = db("GET", "videos_removed/$id")!!.getJSONObject("fields"); assertEquals("https://", kept.getJSONObject("url").getString("stringValue").take(8)); say("taken away in the feed: $id, ${kept.getJSONObject("cr")}")
        val notes = db("GET", "notifications")!!.getJSONArray("documents"); assertEquals(1, notes.length()); assertTrue(notes.toString(), notes.toString().contains("removed your video") && notes.toString().contains("Violence or dangerous acts") && notes.toString().contains("madni1"))

        // ---- the Admin Panel: two people reported one video, it goes; another report is fine; and the first one comes back
        val (bad, fine) = (1..8).map { "clip$it" }.filter { it != id }.take(2)
        for (r in listOf("ali1" to "Copyright", "sara1" to "Spam or scam")) db("POST", "reports?documentId=${r.first}_$bad", "{\"fields\":{${str("vid", bad)},${str("owner", "madni1")},${str("by", r.first)},${str("reason", r.second)},${time("createdAt", now - 60_000)}}}")
        db("POST", "reports?documentId=ali1_$fine", "{\"fields\":{${str("vid", fine)},${str("owner", "madni1")},${str("by", "ali1")},${str("reason", "Other")},${time("createdAt", now - 120_000)}}}")
        PageHostActivity.page = { AdminScreen({}) }; ctx.startActivity(Intent(ctx, PageHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); text("ClipVerse Admin"); text("Total members", 60)
        val list = see(By.scrollable(true)); fun down(t: String): UiObject2 { for (n in 1..12) { ui.findObject(By.textContains(t))?.let { return it }; list.scroll(Direction.DOWN, .5f) }; shot("missing"); throw AssertionError("not found: $t") }
        down("2 reports"); Thread.sleep(3000); shot("4_reports"); say("reports: " + ui.findObjects(By.textContains("⚑")).joinToString { it.text }); down("Taken away"); list.scroll(Direction.DOWN, .3f); down("You: Violence"); Thread.sleep(2500); shot("5_taken")
        see(By.text("Put back")).click(); val t = System.currentTimeMillis(); while (db("GET", "videos/$id") == null && System.currentTimeMillis() - t < 20_000) Thread.sleep(500); assertTrue("back again", db("GET", "videos/$id") != null); assertNull(db("GET", "videos_removed/$id"))
        list.scroll(Direction.UP, 1f); Thread.sleep(1500); down("2 reports"); Thread.sleep(1000); val first = ui.findObjects(By.text("Remove")).minBy { it.visibleBounds.top }; first.click(); text("Remove this video?"); text("Copyright").let { ui.findObjects(By.text("Copyright")).last().click() }; Thread.sleep(500); ui.findObjects(By.text("Remove")).last().click(); assertTrue(ui.wait(Until.gone(By.textContains("Remove this video?")), 20_000)); Thread.sleep(3000)
        assertNull("$bad is gone", db("GET", "videos/$bad")); assertNull("its reports are done", db("GET", "reports/ali1_$bad")); assertNull(db("GET", "reports/sara1_$bad")); assertTrue("the other report stays", db("GET", "reports/ali1_$fine") != null); shot("6_done")
        see(By.text("It is fine")).click(); val t2 = System.currentTimeMillis(); while (db("GET", "reports/ali1_$fine") != null && System.currentTimeMillis() - t2 < 15_000) Thread.sleep(500); assertNull(db("GET", "reports/ali1_$fine")); assertTrue("and its video too", db("GET", "videos/$fine") != null); say("ADMIN GOOD on Android ${Build.VERSION.SDK_INT}")
    }

    /** Google's own message for Europe (the real app id of ClipVerse). Whether there is one depends on AdMob > Privacy & messaging. */
    @Test fun europe() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("cv_ads", "eu"))
        val t = System.currentTimeMillis(); while (AdConsent.mayAsk(ctx) && System.currentTimeMillis() - t < 20_000) Thread.sleep(50); assertFalse("nothing before the answer", AdConsent.mayAsk(ctx))
        while (!AdConsent.open && !AdConsent.allowed && System.currentTimeMillis() - t < 40_000) Thread.sleep(300)
        // a slow phone can miss Google's limit of 10 seconds for the message: no ads then, and the next start asks again
        var again = 0; while (!AdConsent.open && !AdConsent.allowed && again++ < 3) {
            say("no message yet, start again ($again)"); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("cv_ads", "eu"))
            val t3 = System.currentTimeMillis(); while (!AdConsent.open && System.currentTimeMillis() - t3 < 35_000) Thread.sleep(300)
        }
        say("Europe after ${System.currentTimeMillis() - t} ms: message ${AdConsent.open}, ads ${AdConsent.allowed}, can change ${AdConsent.canChange}"); Thread.sleep(5000); shot("7_europe")
        if (AdConsent.open) {
            assertFalse("ads wait", AdConsent.allowed); assertFalse(AdConsent.mayAsk(ctx)); val yes = ui.wait(Until.findObject(By.text("Consent")), 15_000) ?: ui.findObject(By.textContains("onsent")); say("the message: " + ui.findObjects(By.textContains(" ")).take(12).joinToString(" | ") { it.text.orEmpty().take(60) }); yes!!.click()
            val t2 = System.currentTimeMillis(); while (AdConsent.open && System.currentTimeMillis() - t2 < 20_000) Thread.sleep(300); assertFalse(AdConsent.open); assertTrue("ads come now", AdConsent.allowed && AdConsent.mayAsk(ctx)); assertTrue("the choice can be changed", AdConsent.canChange); Thread.sleep(3000); shot("8_after")
        } else assertTrue("no message in AdMob yet: Google itself says that ads may go on, and the app works", AdConsent.allowed && AdConsent.mayAsk(ctx))
        see(By.text("My World")).click(); see(By.text("Home")).click(); Thread.sleep(1500)
        say("EUROPE GOOD on Android ${Build.VERSION.SDK_INT}")
    }

    /** Everybody else: ads are asked for at once, no message comes. */
    @Test fun pakistan() {
        assertTrue("at once, before Google has answered", AdConsent.mayAsk(ctx)); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(15_000)
        say("elsewhere: message ${AdConsent.open}, ads ${AdConsent.allowed}, can change ${AdConsent.canChange}"); assertFalse(AdConsent.open); assertTrue(AdConsent.mayAsk(ctx)); shot("9_elsewhere"); say("ELSEWHERE GOOD")
    }
}
