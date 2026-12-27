package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.clipverse.app.core.taste.TasteStore
import com.clipverse.app.data.model.Chat
import com.clipverse.app.data.model.Chats
import com.clipverse.app.data.model.Msg
import com.clipverse.app.data.repository.FirestoreChatRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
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
 * Search, For You, messages, followers and "Save video" on a phone, against Google's own emulators of the login and the database (10.0.2.2 = the
 * computer that runs this phone) with the rules of this version. Hina and Ali are two more people with their own logins. Nothing here touches the
 * real ClipVerse. Started by .github/social-check.sh.
 */
@RunWith(AndroidJUnit4::class)
class SocialPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val ui = UiDevice.getInstance(ins)
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }; private val docs = "http://10.0.2.2:8080/v1/projects/${FirebaseApp.getInstance().options.projectId}/databases/(default)/documents"
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun shot(n: String) { ui.waitForIdle(1500); ui.takeScreenshot(File(dir, "social_$n.png")) }
    private fun see(s: BySelector, sec: Int = 25): UiObject2 = ui.wait(Until.findObject(s), sec * 1000L) ?: run { shot("missing"); throw AssertionError("not on the page: $s") }
    private fun text(t: String, sec: Int = 25) = see(By.textContains(t), sec)
    private fun gone(t: String, sec: Int = 10) = assertTrue("\"$t\" is still there", ui.wait(Until.gone(By.textContains(t)), sec * 1000L))
    private fun back() { ui.pressBack(); Thread.sleep(900) }
    private fun type(words: String) { val f = see(By.clazz("android.widget.EditText")); f.click(); f.text = words; Thread.sleep(1500) }

    /** the owner of the emulator may do everything */
    private fun db(method: String, path: String, body: String? = null): JSONObject {
        val c = URL("$docs/$path").openConnection() as HttpURLConnection; c.requestMethod = method; c.setRequestProperty("Authorization", "Bearer owner"); c.connectTimeout = 15000; c.readTimeout = 20000
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        val t = (if (c.responseCode < 300) c.inputStream else c.errorStream).bufferedReader().readText(); assertTrue("$method $path: ${c.responseCode} $t", c.responseCode < 300); return JSONObject(t.ifBlank { "{}" })
    }

    /** one more person with an own login on this phone (as if it was another phone) */
    private class Other(val uid: String, val store: FirebaseFirestore, val chats: FirestoreChatRepository)
    private fun person(name: String): Other = runBlocking {
        val app = FirebaseApp.initializeApp(ctx, FirebaseApp.getInstance().options, name.lowercase()); val auth = FirebaseAuth.getInstance(app); auth.useEmulator("10.0.2.2", 9099); val store = FirebaseFirestore.getInstance(app); store.useEmulator("10.0.2.2", 8080)
        val u = auth.createUserWithEmailAndPassword("${name.lowercase()}.${System.currentTimeMillis()}@example.com", "test-1234").await().user!!
        store.collection("users").document(u.uid).set(mapOf("name" to name, "displayName" to name, "following" to emptyList<String>(), "bio" to "$name is here for the test", "joined" to com.google.firebase.Timestamp.now())).await(); Other(u.uid, store, FirestoreChatRepository(store))
    }
    private fun Other.chat(me: String): Chat? = runBlocking { withTimeout(15_000) { chats.chat(uid, me).first() } }
    /** straight from the database (what a phone still remembers may be older) */
    private fun unread(a: String, b: String, who: String): Int = db("GET", "chats/${Chats.id(a, b)}").getJSONObject("fields").getJSONObject("n").getJSONObject("mapValue").getJSONObject("fields").getJSONObject(who).getString("integerValue").toInt()
    private fun Other.words(me: String, enough: (List<Msg>) -> Boolean): List<Msg> = runBlocking { withTimeout(25_000) { chats.messages(Chats.id(uid, me), 50).first { enough(it) } } }
    private fun Other.send(me: String, t: String, video: String = ""): Boolean = runBlocking { chats.send(uid, me, chat(me), t, video).onFailure { say("refused: ${it.message}") }.isSuccess }

    @Test fun everything() {
        FirebaseAuth.getInstance().useEmulator("10.0.2.2", 9099); FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 8080)
        val hina = person("Hina Malik"); val ali = person("Ali Raza"); val now = System.currentTimeMillis()
        val words = listOf("Mehndi night #mehndi #eid", "Six off the last ball #cricket", "Chicken biryani #recipe", "My Eid look #eid", "Rainy day #karachi", "Easy makeup #makeup #eid", "Funny cat #funny")
        for (i in 1..14) db("POST", "videos?documentId=clip$i", """{"fields":{"url":{"stringValue":"https://storage.googleapis.com/exoplayer-test-media-0/shortform_${1 + i % 3}.mp4"},"caption":{"stringValue":"${words[i % 7]}"},"title":{"stringValue":""},"user":{"stringValue":"${if (i % 2 == 0) "Hina Malik" else "Ali Raza"}"},"uid":{"stringValue":"${if (i % 2 == 0) hina.uid else ali.uid}"},"type":{"stringValue":"short"},"duration":{"integerValue":"10"},"views":{"integerValue":"${i * 13}"},"likedBy":{"arrayValue":{}},"comments":{"arrayValue":{}},"createdAt":{"timestampValue":"${Instant.ofEpochMilli(now - i * 3_600_000L)}"}}}""")
        val me = runBlocking { val u = FirebaseAuth.getInstance().createUserWithEmailAndPassword("sara.$now@example.com", "test-1234").await().user!!; u.updateProfile(UserProfileChangeRequest.Builder().setDisplayName("Sara Khan").build()).await(); FirebaseFirestore.getInstance().collection("users").document(u.uid).set(mapOf("name" to "Sara Khan", "following" to listOf(hina.uid), "joined" to com.google.firebase.Timestamp.now()), SetOptions.merge()).await(); u.uid }
        runBlocking { hina.store.collection("users").document(hina.uid).update("following", listOf(me)).await() }
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); see(By.desc("Like"), 60); Thread.sleep(6000)
        ui.findObject(By.textContains("Keep watching"))?.click(); ui.findObject(By.textContains("Don’t allow"))?.click(); Thread.sleep(1500); shot("1_feed")

        // ---- Save video: a finger stays on the video, the sheet comes, the film with logo and last card lies in the gallery
        ui.swipe(ui.displayWidth / 2, ui.displayHeight / 2, ui.displayWidth / 2, ui.displayHeight / 2, 120); text("Save video"); Thread.sleep(1500); shot("2_sheet"); text("Send to"); val t0 = System.currentTimeMillis(); text("Save video").click(); Thread.sleep(1200); shot("3_saving")
        text("Saved to your gallery", 240); say("saved after ${(System.currentTimeMillis() - t0) / 1000} s on Android ${Build.VERSION.SDK_INT}"); shot("4_saved"); film()

        // ---- the video goes to Hina as a message
        Thread.sleep(6500); see(By.desc("Share")).click(); text("Send to"); text("Hina").click(); text("Sent"); shot("5_sent"); val got = hina.words(me) { it.isNotEmpty() }; say("Hina has: $got"); assertEquals(1, got.size); assertTrue(got[0].video.startsWith("clip") && got[0].from == me); back()
        // Hina answers: the number stands on the bubble, the words come live
        assertTrue(hina.send(me, "Wah, so pretty! 😍")); see(By.desc("Messages")); Thread.sleep(2500); shot("6_badge"); text("1"); see(By.desc("Messages")).click(); text("Wah, so pretty!"); shot("7_inbox"); text("Hina Malik").click(); text("Wah, so pretty!"); Thread.sleep(3500); shot("8_chat")
        assertEquals("it is marked as read", 0, unread(me, hina.uid, me)); type("Thank you! Come on Sunday"); see(By.desc("Send")).click(); Thread.sleep(1500); hina.words(me) { l -> l.any { it.text == "Thank you! Come on Sunday" } }; shot("9_answer"); text("Sent")
        runBlocking { hina.chats.read(hina.uid, Chats.id(me, hina.uid)) }; text("Seen", 15); assertTrue(hina.send(me, "I will! 🌿")); text("I will!", 15); assertTrue("five more, both said yes", (1..5).all { hina.send(me, "Message $it") }); text("Message 5", 15); Thread.sleep(1500); shot("10_live")
        assertEquals("a video of mine with a link", true, runBlocking { hina.chats.send(hina.uid, me, hina.chat(me), "", "clip3").isSuccess }); Thread.sleep(3000); shot("11_video")
        val mine = hina.words(me) { true }.first { it.text.startsWith("Thank you!") }; runBlocking { assertTrue(hina.chats.heart(hina.uid, Chats.id(me, hina.uid), mine.id, true).isSuccess); assertFalse("nobody takes back the words of somebody else", hina.chats.takeBack(hina.uid, hina.chat(me)!!, mine).isSuccess) }
        ui.pressBack(); Thread.sleep(800); if (!ui.hasObject(By.text("Chats"))) back()

        // ---- a stranger: at most three messages, no words outside, then yes
        assertTrue(ali.send(me, "Hello dear")); assertTrue(ali.send(me, "Are you there?")); assertTrue(ali.send(me, "Please answer")); assertFalse("the fourth one is refused", ali.send(me, "Hello???")); text("Requests").click(); text("Wants to send you a message"); assertFalse(ui.hasObject(By.textContains("Hello dear"))); shot("12_request")
        text("Ali Raza").click(); text("wants to write to you"); text("Never send money"); shot("13_careful"); assertEquals("he does not see that it was read", 3, unread(me, ali.uid, me)); see(By.text("Yes")).click(); see(By.clazz("android.widget.EditText")); Thread.sleep(2500); assertEquals(0, unread(me, ali.uid, me)); assertTrue("now he can go on", ali.send(me, "Thank you!")); text("Thank you!")
        // ... and blocked
        see(By.desc("More")).click(); text("Block Ali").click(); see(By.text("Block")).click(); Thread.sleep(3000); assertFalse("a blocked person cannot write", ali.send(me, "Why?")); text("Chats"); shot("14_blocked"); assertFalse(ui.hasObject(By.text("Ali Raza"))); back()

        // ---- Search, hashtag, followers
        see(By.desc("Search")).click(); text("Hashtags people use now"); Thread.sleep(2500); shot("15_search"); type("biriani"); text("Chicken biryani"); Thread.sleep(1500); shot("16_typo"); type("hina"); text("People"); text("Hina Malik"); Thread.sleep(1200); shot("17_person"); assertFalse("a blocked person is not found", run { type("ali"); ui.hasObject(By.text("Ali Raza")) })
        type("eid"); see(By.text("#eid")).click(); text("Make a video with #eid"); Thread.sleep(3000); shot("18_hashtag"); back(); back(); if (ui.hasObject(By.clazz("android.widget.EditText"))) back()
        see(By.text("My Verse")).click(); text("Followers").click(); text("Hina Malik"); Thread.sleep(1500); shot("19_followers"); see(By.text("Following")); back()
        see(By.text("My World")).click(); see(By.desc("Like")); for (i in 1..3) { ui.swipe(ui.displayWidth / 2, ui.displayHeight * 3 / 4, ui.displayWidth / 2, ui.displayHeight / 4, 12); Thread.sleep(3500) }; shot("20_after_swipes")
        val taste = File(ctx.filesDir, "taste_${me.filter { it.isLetterOrDigit() }}.txt"); TasteStore.flush(ctx); say("learned: ${taste.readText().lines().filter { it.isNotBlank() }.joinToString(" | ") { it.replace('\t', ' ') }.take(500)}"); assertTrue(taste.readText().contains("v\tclip"))
        say("ALL GOOD")
    }

    /** the newest film of ClipVerse in the gallery: size, length, sound, and pictures of the beginning, the second half and the last card */
    private fun film() {
        val p = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE)
        ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, p, MediaStore.Video.Media.DISPLAY_NAME + " LIKE 'ClipVerse_%'", null, MediaStore.Video.Media._ID + " DESC").use { c ->
            assertTrue("a film is in the gallery", c != null && c.moveToFirst()); val uri = android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c!!.getLong(0)); val m = MediaMetadataRetriever(); m.setDataSource(ctx, uri)
            fun x(k: Int) = m.extractMetadata(k)
            val ms = x(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); say("film: ${c.getString(1)} ${c.getLong(2) / 1024} KB, ${x(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)}x${x(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)}, $ms ms, sound ${x(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)}, ${x(MediaMetadataRetriever.METADATA_KEY_BITRATE)} bit/s")
            assertEquals("sound is there", "yes", x(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)); assertEquals(720, minOf(x(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(), x(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()))
            for ((n, at) in listOf("a" to 700L, "b" to (ms - 1600) * 3 / 4, "c" to ms - 500)) m.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { f -> File(dir, "social_film_$n.png").outputStream().use { f.compress(Bitmap.CompressFormat.PNG, 90, it) } }; m.release()
        }
    }
}
