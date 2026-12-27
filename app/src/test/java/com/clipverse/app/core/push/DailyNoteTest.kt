package com.clipverse.app.core.push

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.taste.TasteStore
import com.clipverse.app.data.model.CvUser
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.repository.AuthRepository
import com.clipverse.app.data.repository.ProfileRepository
import com.clipverse.app.data.repository.ShortsPage
import com.clipverse.app.data.repository.VideoRepository
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.Calendar

/** The one note a day and the news about new videos, with pretended services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DailyNoteTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val user = MutableStateFlow<CvUser?>(null)
    private var videos = listOf<ShortVideo>(); private var own = listOf<ShortVideo>(); private var broken = false
    /** seven in the evening of today */
    private val now = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 19); set(Calendar.MINUTE, 0) }.timeInMillis; private val day = 86_400_000L

    @Suppress("UNCHECKED_CAST") private fun <T> nothing(c: Class<T>): T = Proxy.newProxyInstance(c.classLoader, arrayOf(c)) { _, m, _ -> throw UnsupportedOperationException(m.name) } as T
    private inner class Videos : VideoRepository by nothing(VideoRepository::class.java) {
        override suspend fun loadNewest(cursor: Any?, pageSize: Int): ShortsPage { if (broken) throw java.io.IOException("no internet"); return ShortsPage(videos.sortedByDescending { it.createdAt }, null, true) }
        override suspend fun loadTop(limit: Int) = videos.sortedByDescending { it.views }.take(limit)
        override suspend fun loadBlocked(myUid: String) = setOf("bad"); override suspend fun loadFollowing(myUid: String) = setOf("ali")
    }
    private inner class Profiles : ProfileRepository by nothing(ProfileRepository::class.java) { override suspend fun videosBy(uid: String) = own }
    private inner class Auth : AuthRepository by nothing(AuthRepository::class.java) { override val user = this@DailyNoteTest.user; override val forcedOut = MutableStateFlow(false) }
    private fun pretend(name: String, value: Any) { val f = ServiceLocator::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }; val lazy = f.get(ServiceLocator)!!; lazy.javaClass.getDeclaredField("_value").apply { isAccessible = true }.set(lazy, value) }
    private fun v(id: String, by: String = "ali", days: Double = 30.0, views: Long = 50, caption: String = "Caption of $id", muted: Boolean = false) =
        ShortVideo(id, "https://x.invalid/$id.mp4", caption, "", by.replaceFirstChar { it.uppercase() }, by, views, emptyList(), emptyList(), "", (now - days * day).toLong(), crMuted = muted)
    private val p get() = app.getSharedPreferences("cv_notes", Context.MODE_PRIVATE)
    private fun lastOpen(days: Double) = p.edit().putLong("last_open", (now - days * day).toLong()).commit()
    private fun shown(): List<Notification> = shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).allNotifications
    private fun title(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString(); private fun body(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private fun run(at: Long = now) = runBlocking { DailyNote.run(app, at) }

    @Before fun start() {
        ServiceLocator.init(app); runCatching { com.google.firebase.FirebaseApp.initializeApp(app) }
        pretend("auth", Auth()); pretend("videos", Videos()); pretend("profiles", Profiles()); shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); PushChannel.ensure(app)
        TasteStore.of(app, null); TasteStore.forget(app); lastOpen(2.0); DailyNote.pictures = { null }
    }

    @Test fun aVideoOnceADay() {
        videos = listOf(v("a"), v("b", "omar")); assertEquals(Note.PICKS, run()); val n = shown().single(); println("NOTE ${title(n)} | ${body(n)}")
        assertEquals("A video you may like", title(n)); assertTrue(body(n), body(n).matches(Regex("@(Ali|Omar): Caption of [ab]"))); assertEquals("clipverse_picks", n.channelId); assertEquals("Turn these off", n.actions.single().title)
        assertNull("not twice a day", run(now + 1000)); assertEquals(1, p.getInt("ignored", 0))
        assertEquals("the other one on the next day", Note.PICKS, run(now + day)); assertNull("nothing is told twice", run(now + 2 * day)); assertEquals(1, shown().size)
    }
    @Test fun withItsPicture() {
        val b = android.graphics.Bitmap.createBitmap(1200, 630, android.graphics.Bitmap.Config.RGB_565); val asked = ArrayList<String>(); DailyNote.pictures = { asked += it; b }; videos = listOf(v("a")); run()
        val n = shown().single(); assertEquals(listOf("a"), asked); assertEquals("android.app.Notification\$BigPictureStyle", n.extras.getString(Notification.EXTRA_TEMPLATE)); assertNotNull(n.getLargeIcon())
    }
    @Test fun tapOpensTheVideo() { videos = listOf(v("a")); run(); val i = shadowOf(shown().single().contentIntent).savedIntent; assertEquals("a", i.getStringExtra("vid")); PendingOpen.videoId.value = null; PendingOpen.fromIntent(i); assertEquals("a", PendingOpen.videoId.value) }
    @Test fun manyNewOnes() { videos = listOf(v("a", days = .5), v("b", "omar", 1.0), v("c", "zoya", 1.5), v("old")); run(); val n = shown().single(); assertEquals("3 new videos on ClipVerse", title(n)); assertFalse("a new one is shown", "old" in body(n)) }
    @Test fun notTheseVideos() {
        user.value = CvUser("me", "Sara", "sara@example.invalid", null); TasteStore.of(app, "me").apply { seen["seen"] = now - 5 * day; never += "no" }
        videos = listOf(v("mine", "me"), v("blocked", "bad"), v("seen"), v("no"), v("muted", muted = true)); assertNull(run()); assertTrue(shown().isEmpty()); assertEquals("a day without a note does not count", 0, p.getInt("ignored", 0))
        assertFalse("and an example has nothing either, only what is allowed", runBlocking { DailyNote.example(app) }.let { it && shown().any { n -> "blocked" in body(n) || "mine" in body(n) } })
    }
    @Test fun whoWasHereToday() { videos = listOf(v("a")); lastOpen(.4); assertNull(run()); lastOpen(2.0); val night = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 23) }.timeInMillis; assertNull("not at night", run(night)); assertTrue(shown().isEmpty()) }
    @Test fun offIsOff() {
        videos = listOf(v("a")); run(); val off = shadowOf(shown().single().actions.single().actionIntent).savedIntent; NoteOff().onReceive(app, off)
        assertFalse(Notes.on(app, Note.PICKS)); assertTrue("it goes away", shown().isEmpty()); assertNull(run(now + day)); assertTrue(Notes.on(app, Note.NEW))
        Notes.set(app, Note.PICKS, true); assertEquals("on again", null, run(now + day)); videos = listOf(v("a"), v("b")); assertEquals(Note.PICKS, run(now + day))
    }
    @Test fun noPermission() { shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS); videos = listOf(v("a")); assertNull(run()); assertFalse(PushChannel.may(app)); assertTrue(shown().isEmpty()) }
    @Test fun noInternetIsAnError() { broken = true; assertTrue("the job tries again", runCatching { run() }.isFailure); assertFalse(runBlocking { DailyNote.example(app) }) }

    @Test fun viewsOfMyVideos() {
        user.value = CvUser("me", "Sara", "sara@example.invalid", null); own = listOf(v("m1", "me", views = 1200), v("m2", "me", views = 90)); assertNull("the first look: old numbers are no news", run()); assertTrue(shown().isEmpty())
        own = listOf(v("m1", "me", views = 1300), v("m2", "me", views = 130)); assertEquals(Note.MINE, run(now + day)); val n = shown().single(); println("NOTE ${title(n)} | ${body(n)}")
        assertEquals("Your video passed 100 views 🎉", title(n)); assertEquals("\"Caption of m2\" has 130 views now.", body(n)); assertEquals("clipverse_mine", n.channelId); assertNull("no button", n.actions)
        own = listOf(v("m1", "me", views = 5400), v("m2", "me", views = 700)); videos = listOf(v("a")); assertEquals("only one note a day, the bigger news", Note.MINE, run(now + 2 * day)); assertTrue(shown().any { title(it) == "Your video passed 5,000 views 🎉" })
        assertEquals("nothing new of mine: a video", Note.PICKS, run(now + 3 * day)); Notes.set(app, Note.MINE, false); own = listOf(v("m1", "me", views = 20_000)); videos = emptyList(); assertNull(run(now + 4 * day))
    }

    @Test fun openingTheAppStartsAgain() {
        videos = listOf(v("a")); run(); p.edit().putInt("ignored", 5).commit(); DailyNote.opened(app); assertEquals(0, p.getInt("ignored", -1)); assertTrue("the note is not needed any more", shown().isEmpty())
        assertTrue(System.currentTimeMillis() - p.getLong("last_open", 0) < 5000); assertEquals(1, p.getString("hours", "")!!.split(',').sumOf { it.toInt() })
        DailyNote.opened(app); assertEquals("the same visit counts once", 1, p.getString("hours", "")!!.split(',').sumOf { it.toInt() })
    }

    // ---------------------------------------------------------------- somebody I follow posted a video

    private fun push(d: Map<String, String>) { Robolectric.buildService(ClipFcmService::class.java).create().get().onMessageReceived(RemoteMessage.Builder("x@fcm.googleapis.com").apply { d.forEach { (k, x) -> addData(k, x) } }.build()) }
    private val new = mapOf("kind" to "new", "vid" to "clip7", "by" to "ali", "title" to "@Ali posted a new video", "body" to "My cat")

    @Test fun newVideo() {
        push(new); assertTrue("nobody is logged in on this phone", shown().isEmpty()); user.value = CvUser("me", "Sara", "sara@example.invalid", null)
        push(new); val n = shown().single(); assertEquals("@Ali posted a new video", title(n)); assertEquals("My cat", body(n)); assertEquals("clipverse_new", n.channelId); assertEquals("clip7", shadowOf(n.contentIntent).savedIntent.getStringExtra("vid"))
        push(new + ("vid" to "clip8") + ("body" to "Another one")); assertEquals("the newest of the same person", listOf("Another one"), shown().map { body(it) }); push(new + ("by" to "zoya") + ("vid" to "z1")); assertEquals(2, shown().size)
        Notes.set(app, Note.NEW, false); push(new + ("by" to "omar") + ("vid" to "o1")); assertEquals("switched off", 2, shown().size)
    }
    @Test fun oldNotificationsStayAsTheyWere() {
        push(mapOf("title" to "ClipVerse", "body" to "@Ali liked your video", "vid" to "clip7")); val n = shown().single(); assertEquals("clipverse_general", n.channelId); assertEquals("@Ali liked your video", body(n)); assertNotNull(n.contentIntent)
    }
    @Test fun switchedOffInThePhone() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager; nm.deleteNotificationChannel("clipverse_picks"); nm.createNotificationChannel(android.app.NotificationChannel("clipverse_picks", "x", NotificationManager.IMPORTANCE_NONE))
        assertFalse(Notes.on(app, Note.PICKS)); assertTrue(Notes.shut(app, "clipverse_picks")); videos = listOf(v("a")); assertNull(run())
    }
    @Test fun anExampleCountsForNothing() { videos = listOf(v("a")); assertTrue(runBlocking { DailyNote.example(app) }); assertEquals(0L, p.getLong("last_note", 0)); assertEquals("", p.getString("picked", "")); assertEquals(Note.PICKS, run()) }
}
