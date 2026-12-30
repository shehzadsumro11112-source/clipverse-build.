package com.clipverse.app.feature.join

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.CvNotification
import com.clipverse.app.data.model.CvUser
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.repository.AuthRepository
import com.clipverse.app.data.repository.ProfileRepository
import com.clipverse.app.data.repository.ShortsPage
import com.clipverse.app.data.repository.VideoRepository
import com.clipverse.app.feature.auth.AuthScreen
import com.clipverse.app.feature.auth.AuthViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

/**
 * What somebody without an account sees and what happens after joining, with pretended services.
 * Only with UI_TEST=1 and one test per run (Compose keeps its clock for the whole process). SHOTS_OUT = a folder for pictures.
 */
@RunWith(RobolectricTestRunner::class)
class JoinPagesTest {
    private val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }
    private val done = ArrayList<String>()
    private val videos = (1..12).map { ShortVideo("v$it", "https://example.invalid/$it.mp4", "Video $it", "Video $it", "Hina", "h$it", 5L, emptyList(), emptyList(), "", 1_798_286_400_000L - it * 3600_000L) }
    private val user = MutableStateFlow<CvUser?>(null)

    @Suppress("UNCHECKED_CAST") private fun <T> nothing(c: Class<T>): T = Proxy.newProxyInstance(c.classLoader, arrayOf(c)) { _, m, _ -> throw UnsupportedOperationException("not in this test: ${m.name}") } as T
    private inner class Videos : VideoRepository by nothing(VideoRepository::class.java) {
        override suspend fun loadShorts(cursor: Any?, pageSize: Int) = ShortsPage(videos, null, true)
        override suspend fun loadLongs(cursor: Any?, pageSize: Int) = ShortsPage(videos.map { it.copy(type = "long") }, null, true)
        override suspend fun loadTrending(limit: Int) = videos; override suspend fun getVideo(id: String) = videos.first { it.id == id }
        override suspend fun loadProfileName(uid: String) = "Emily Carter"; override suspend fun loadFollowing(myUid: String) = emptySet<String>(); override suspend fun loadBlocked(myUid: String) = emptySet<String>()
        override suspend fun setLike(videoId: String, uid: String, like: Boolean) = Result.success(Unit).also { done += "like $videoId $uid $like" }
        override suspend fun setFollow(myUid: String, targetUid: String, follow: Boolean) = Result.success(Unit).also { done += "follow $targetUid $myUid $follow" }
        override suspend fun setSave(videoId: String, uid: String, save: Boolean) = Result.success(Unit).also { done += "save $videoId $uid $save" }
        override suspend fun countView(videoId: String) {}
        override suspend fun notify(to: String, from: String, fromName: String, type: String, videoId: String, text: String) { done += "notify $to $type" }
        override suspend fun loadSavedSounds(myUid: String) = emptyList<com.clipverse.app.data.model.SoundRef>(); override suspend fun loadSafe(myUid: String) = com.clipverse.app.data.model.SafePrefs(); override suspend fun safeOf(uid: String) = com.clipverse.app.data.model.SafePublic(false, emptySet())
    }
    private inner class Profiles : ProfileRepository by nothing(ProfileRepository::class.java) {
        override suspend fun loadUser(uid: String) = ProfileUser(uid, if (uid == "me") "Emily Carter" else "Hina", "", "", "", false, false, emptyList(), true)
        override suspend fun countFollowers(uid: String) = 3L; override suspend fun videosBy(uid: String) = videos.take(5); override suspend fun likedBy(uid: String) = emptyList<ShortVideo>(); override suspend fun savedBy(uid: String) = emptyList<ShortVideo>()
        override suspend fun loadRecentUsers(limit: Int) = emptyList<ProfileUser>(); override suspend fun loadNotifications(uid: String) = emptyList<CvNotification>()
        override suspend fun ensureProfile(uid: String) = false; override suspend fun membersSoFar() = 33L; override suspend fun member(uid: String, mine: Boolean) = 34L to 1_798_286_400_000L
    }
    private inner class Auth : AuthRepository by nothing(AuthRepository::class.java) { override val user = this@JoinPagesTest.user; override val forcedOut = MutableStateFlow(false); override suspend fun getIdToken(): String? = null }
    private fun pretend(name: String, value: Any) { val f = ServiceLocator::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }; val lazy = f.get(ServiceLocator)!!; lazy.javaClass.getDeclaredField("_value").apply { isAccessible = true }.set(lazy, value) }

    private fun live(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS); Thread.sleep(12) } }
    @org.junit.Before fun alone() = assumeTrue(System.getenv("UI_TEST") != null)
    private fun open(size: String = NORMAL, font: Float = 1f, content: @Composable () -> Unit): ComponentActivity {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware"); ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16)); RuntimeEnvironment.setQualifiers("+$size"); RuntimeEnvironment.setFontScale(font)
        ServiceLocator.init(RuntimeEnvironment.getApplication()); runCatching { com.google.firebase.FirebaseApp.initializeApp(RuntimeEnvironment.getApplication()) }
        pretend("auth", Auth()); pretend("videos", Videos()); pretend("profiles", Profiles())
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get(); a.setContent { ClipVerseTheme { Box(Modifier.fillMaxSize().background(CvColors.Background)) { content() } } }; live(1500); return a
    }
    private fun shot(name: String, w: Window) { val v = w.decorView; if (v.width == 0 || out == null) return; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); PixelCopy.request(w, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper(); File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun top(a: ComponentActivity): Window = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window ?: a.window
    private fun nodes(w: Window): List<Pair<String, android.graphics.Rect>> {
        val found = ArrayList<Pair<String, android.graphics.Rect>>()
        fun walk(v: View) {
            if (v is androidx.compose.ui.node.RootForTest) { fun sem(n: SemanticsNode) { val r = n.boundsInWindow; val t = (n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty() + " " + n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()).trim(); if (t.isNotEmpty()) found += t to android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()); n.children.forEach(::sem) }; sem(v.semanticsOwner.unmergedRootSemanticsNode) }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(w.decorView); return found
    }
    private fun texts(w: Window) = nodes(w).map { it.first }
    private fun tap(w: Window, text: String) {
        val seen = nodes(w).filter { !it.second.isEmpty }; val all = seen.filter { it.first == text }.ifEmpty { seen.filter { text in it.first } }; assertTrue("\"$text\" is on the page: ${texts(w)}", all.isNotEmpty()); val r = all.first().second
        val t = android.os.SystemClock.uptimeMillis(); for (k in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { w.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, k, r.exactCenterX(), r.exactCenterY(), 0)); ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS) }; live(600)
    }

    /** pictures of every page, on a normal phone, on a small one, and with big letters */
    @Test fun pages() {
        val frame = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 360f, 640f, 0xFFFFA64D.toInt(), 0xFF3B2A8C.toInt(), android.graphics.Shader.TileMode.CLAMP) }) }
        val dec = 1_798_286_400_000L; val want = System.getenv("JOIN_PAGE")
        val all: List<Pair<String, @Composable () -> Unit>> = listOf(
            "like" to { JoinWords(JoinAsk(JoinWhy.LIKE, "Hina", "h1"), vm(), {}, {}) }, "post" to { JoinWords(JoinAsk(JoinWhy.POST, picture = frame), vm(), {}, {}) }, "break" to { JoinWords(JoinAsk(JoinWhy.BREAK), vm(), {}, {}) },
            "opening" to { Busy("Opening Google…", null, false) }, "noway" to { Busy(null, "Google sign-in does not work on this phone right now. Please use your e-mail instead. (S-silent C-12500 T-8)", false) }, "closed" to { Busy(null, null, true) },
            "facts" to { PlainWords({}, {}) }, "guest" to { GuestPage({}, {}) }, "join" to { JoinDoor.signUp = true; AuthScreen({}, vm()) }, "login" to { JoinDoor.signUp = false; AuthScreen({}, vm()) },
            "welcome" to { WelcomePage("Emily", CardOwner("Emily Carter", Member(34, dec), null), 0L, false, {}, {}) }, "posting" to { WelcomePage("Emily", CardOwner("Emily Carter", Member(34, dec), null), 0L, true, {}, {}) },
            "card" to { CardPage(CardOwner("Emily Carter", Member(34, dec), null), true) {} }, "strip" to { GuestStrip() }
        )
        for ((n, c) in all) if (want == null || n in want.split(",")) for ((s, size, font) in listOf(Triple("n", NORMAL, 1f), Triple("l", LOW, 1f), Triple("s", SMALL, 1f), Triple("b", NORMAL, 1.4f))) {
            if (s != "n" && n in listOf("card", "strip", "posting")) continue
            val a = open(size, font, c); live(if (n == "welcome") 2500 else 700); shot("p_${n}_$s", a.window); println("SHOT $n $s ${texts(a.window)}"); a.finish(); live(100)
        }
    }
    @Composable private fun vm(): AuthViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    /** the login page in a moment that needs Google */
    @Composable private fun Busy(doing: String?, error: String?, closed: Boolean) {
        val m = vm(); androidx.compose.runtime.remember { JoinDoor.signUp = false; true }; AuthScreen({}, m)
        androidx.compose.runtime.LaunchedEffect(Unit) { m.state = m.state.copy(loading = doing != null, google = doing, error = error, closed = closed) }
    }

    /** A guest taps the heart: the sheet comes, and after joining the like is there without a second tap; the same with the plus. */
    @Test fun likeWaitsForTheLogin() {
        val a = open { com.clipverse.app.core.navigation.AppNavigation() }; shot("f_1_feed", a.window); println("SHOT feed ${texts(a.window)}")
        tap(a.window, "Like"); assertEquals(JoinWhy.LIKE, JoinDoor.ask?.why); live(900); shot("f_2_sheet", top(a)); println("SHOT sheet ${texts(top(a))}")
        assertTrue(texts(top(a)).any { "Continue with Google" in it }); assertTrue("nothing was sent", done.isEmpty())
        user.value = CvUser("me", "Emily Carter", "emily@example.invalid", null); live(2500); assertEquals(null, JoinDoor.ask); assertTrue("$done", done.count { Regex("like v\\d+ me true").matches(it) } == 1); shot("f_3_after", top(a))
        // logged out again: the plus on the photo
        user.value = null; live(900); done.clear(); tap(a.window, "Follow"); assertEquals(JoinWhy.FOLLOW, JoinDoor.ask?.why); live(700); shot("f_4_follow", top(a)); tap(top(a), "Not now"); live(700); assertEquals(null, JoinDoor.ask)
        user.value = CvUser("me", "Emily Carter", "emily@example.invalid", null); live(2000); assertTrue("\"Not now\" means not later either: $done", done.isEmpty())
    }
    /** A new member: the like is sent, the welcome page comes with the own number; and comments open after it was closed. */
    @Test fun newMemberIsWelcomed() {
        val a = open { com.clipverse.app.core.navigation.AppNavigation() }; val old = Gift.justJoined; val gift = Gift.madeAt; Gift.justJoined = { true }; Gift.madeAt = { System.currentTimeMillis() }
        try {
            tap(a.window, "Like"); user.value = CvUser("me", "Emily Carter", "emily@example.invalid", null); live(1200); shot("w_1_making", top(a)); assertTrue("${texts(top(a))}", texts(top(a)).any { "Welcome, Emily!" in it }); assertTrue("the video waits", JoinDoor.welcoming)
            live(6000); assertTrue("$done", done.count { Regex("like v\\d+ me true").matches(it) } == 1); shot("w_2_welcome", top(a)); println("SHOT ${texts(top(a))}"); assertTrue("${texts(top(a))}", texts(top(a)).any { "founding member No. 34" in it } && texts(top(a)).none { "No ads" in it })
            tap(top(a), "Keep watching"); live(500); assertTrue("the video goes on", !JoinDoor.welcoming); assertEquals(a.window, top(a))
            // the bubble: joined, welcomed, then the comments are open
            user.value = null; live(900); val r = nodes(a.window).filter { !it.second.isEmpty && it.first == "0" }[1].second; val t = android.os.SystemClock.uptimeMillis(); for (k in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, k, r.exactCenterX(), r.exactCenterY(), 0)); ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS) }; live(900)
            shot("w_3_comments", top(a)); println("SHOT ${texts(top(a))}"); tap(top(a), "Add comment"); assertEquals(JoinWhy.COMMENT, JoinDoor.ask?.why); live(600); shot("w_4_ask", top(a)); user.value = CvUser("me2", "Emily Carter", "emily2@example.invalid", null); live(7000)
            assertTrue("${texts(top(a))}", texts(top(a)).any { "Welcome, Emily!" in it }); tap(top(a), "Keep watching"); live(900); shot("w_5_comments_open", top(a)); println("SHOT ${texts(top(a))}"); assertTrue("${texts(top(a))}", texts(top(a)).none { "Welcome" in it } && top(a) != a.window)
            // logged out and in again at once: this account was welcomed already
            user.value = null; live(900); user.value = CvUser("me2", "Emily Carter", "emily2@example.invalid", null); live(1500); assertTrue("welcomed once", texts(top(a)).none { "Welcome, Emily" in it } && !JoinDoor.welcoming)
        } finally { Gift.justJoined = old; Gift.madeAt = gift }
    }
    /** Every tab without an account: nothing sends the person away to a login form. */
    @Test fun guestWalk() {
        val a = open { com.clipverse.app.core.navigation.AppNavigation() }
        for (t in listOf("Home", "Upload", "Edit", "Verse Book", "My Verse")) if (texts(a.window).any { it == t }) { val all = nodes(a.window).filter { it.first == t }; val r = all.last().second; val n = android.os.SystemClock.uptimeMillis(); for (k in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(n, n + 40, k, r.exactCenterX(), r.exactCenterY(), 0)); ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS) }; live(1800); shot("g_" + t.replace(" ", ""), top(a)); println("SHOT $t: ${texts(top(a)).take(40)}") }
    }
    /** the golden line on a profile */
    @Test fun profileShowsTheNumber() {
        user.value = CvUser("me", "Emily Carter", "emily@example.invalid", null); val a = open { com.clipverse.app.feature.profile.ProfileScreen() }; live(1500); shot("h_profile", a.window); assertTrue("${texts(a.window)}", texts(a.window).any { "Founding member No. 34" in it })
        tap(a.window, "Founding member No. 34"); live(2500); shot("h_card", top(a)); assertTrue("${texts(top(a))}", texts(top(a)).any { "Share my card" in it })
    }
    private companion object { const val NORMAL = "w393dp-h852dp-420dpi"; const val SMALL = "w320dp-h568dp-320dpi"; const val LOW = "w360dp-h760dp-320dpi" }
}
