package com.clipverse.app

import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.join.Gift
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Joining for real, from the heart to the member card, but against Google's own emulators of the login and the database (10.0.2.2 = the computer
 * that runs this phone) with the live rules. Nothing here touches the real ClipVerse. Started by .github/join-check.sh.
 */
@RunWith(AndroidJUnit4::class)
class JoinPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val ui = UiDevice.getInstance(ins)
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }; private val docs = "http://10.0.2.2:8080/v1/projects/${com.google.firebase.FirebaseApp.getInstance().options.projectId}/databases/(default)/documents"
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun shot(n: String) { ui.waitForIdle(1500); ui.takeScreenshot(File(dir, "join_$n.png")) }
    private fun see(s: BySelector, sec: Int = 25): UiObject2 = ui.wait(Until.findObject(s), sec * 1000L) ?: run { shot("missing"); throw AssertionError("not on the page: $s") }
    private fun text(t: String, sec: Int = 25) = see(By.textContains(t), sec)

    /** the owner of the emulator may do everything */
    private fun db(method: String, path: String, body: String? = null): JSONObject {
        val c = URL("$docs/$path").openConnection() as HttpURLConnection; c.requestMethod = method; c.setRequestProperty("Authorization", "Bearer owner"); c.connectTimeout = 15000; c.readTimeout = 20000
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        val t = (if (c.responseCode < 300) c.inputStream else c.errorStream).bufferedReader().readText(); assertTrue("$method $path: ${c.responseCode} $t", c.responseCode < 300); return JSONObject(t.ifBlank { "{}" })
    }
    private fun JSONObject.f(name: String, kind: String) = optJSONObject("fields")?.optJSONObject(name)?.opt(kind)?.toString()

    @Test fun fromTheHeartToTheCard() {
        FirebaseAuth.getInstance().useEmulator("10.0.2.2", 9099); FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 8080)
        val now = System.currentTimeMillis()
        for (i in 1..8) db("POST", "users?documentId=old$i", """{"fields":{"name":{"stringValue":"Member $i"},"following":{"arrayValue":{}}${if (i > 2) ""","joined":{"timestampValue":"${Instant.ofEpochMilli(now - (30L - i) * 86_400_000L)}"}""" else ""}}}""")
        for (i in 1..7) db("POST", "videos?documentId=v$i", """{"fields":{"url":{"stringValue":"https://storage.googleapis.com/exoplayer-test-media-0/shortform_${1 + i % 3}.mp4"},"title":{"stringValue":"Test video $i"},"caption":{"stringValue":"Test video $i"},"user":{"stringValue":"Member 1"},"uid":{"stringValue":"old1"},"type":{"stringValue":"${if (i == 7) "long" else "short"}"},"views":{"integerValue":"$i"},"likedBy":{"arrayValue":{}},"savedBy":{"arrayValue":{}},"comments":{"arrayValue":{}},"createdAt":{"timestampValue":"${Instant.ofEpochMilli(now - i * 3_600_000L)}"}}}""")
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); text("Test video", 60); shot("1_feed")

        see(By.desc("Like")).click(); text("Continue with Google"); shot("2_sheet"); text("Use e-mail").click(); text("Create my account"); val box = ui.findObjects(By.clazz("android.widget.EditText")); assertEquals("name, e-mail, password", 3, box.size)
        val mail = "emily.$now@example.com"; box[0].text = "Emily Carter"; box[1].text = mail; box[2].text = "test-$now"; ui.waitForIdle(1000); shot("3_form"); text("Create my account").click()
        text("Welcome, Emily", 40); text("founding member No.", 40); Thread.sleep(2500); shot("4_welcome"); val told = text("founding member No.").text; say("page: $told"); assertTrue(told, "No. 9." in told); text("No ads until"); assertTrue("the gift has started", Gift.adFree())

        val uid = FirebaseAuth.getInstance().currentUser!!.uid; val me = db("GET", "users/$uid"); say("profile: ${me.optJSONObject("fields")?.toString()?.take(600)}")
        assertEquals("the number is written down", "9", me.f("founder", "integerValue")); assertEquals("Emily Carter", me.f("name", "stringValue")); assertTrue("the day of joining is there", me.f("joined", "timestampValue") != null); assertFalse("the e-mail is NOT where others can read it", "example.com" in me.toString())
        val liked = (1..7).filter { uid in db("GET", "videos/v$it").toString() }; say("liked: $liked"); assertEquals("the like that was wanted is there, only one", 1, liked.size)

        text("Share my card").click(); Thread.sleep(4000); shot("5_share"); ui.pressBack(); Thread.sleep(1500); if (!ui.hasObject(By.textContains("Keep watching"))) { ui.pressBack(); Thread.sleep(1200) }
        File(ctx.cacheDir, "wish/clipverse-member-9.jpg").let { assertTrue("the picture for sharing is there", it.length() > 50_000); it.copyTo(File(dir, "join_poster.jpg"), true) }
        text("Keep watching").click(); Thread.sleep(1500); ui.findObject(By.textContains("llow ClipVerse"))?.let { say("Android asks about notifications now"); shot("6_notify"); ui.pressBack() }
        text("My Verse").click(); see(By.textContains("Founding member No. 9"), 40); Thread.sleep(1500); shot("7_profile")

        // the next one to join gets the next number, and somebody who comes back is not welcomed as new
        ins.runOnMainSync { ServiceLocator.auth.signOut() }; text("Your place in ClipVerse", 40); shot("8_guest"); text("I have an account").click(); text("Welcome back"); val b = ui.findObjects(By.clazz("android.widget.EditText")); assertEquals(2, b.size); b[0].text = mail; b[1].text = "test-$now"; ui.waitForIdle(1000); shot("9_login")
        see(By.text("Log in")).click(); see(By.textContains("Founding member No. 9"), 40); Thread.sleep(2500); shot("10_back"); assertFalse("no second welcome", ui.hasObject(By.textContains("Welcome, Emily"))); assertTrue("still the same gift", Gift.adFree())
        say("DONE: joined, liked, number 9 kept, came back")
    }
}
