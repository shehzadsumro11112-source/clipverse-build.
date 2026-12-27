package com.clipverse.app.feature

import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.data.model.Audience
import com.clipverse.app.data.model.CommentRule
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.CvUser
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.SafePrefs
import com.clipverse.app.data.model.SafePublic
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.model.VideoPlace
import com.clipverse.app.data.repository.AuthRepository
import com.clipverse.app.data.repository.ProfileRepository
import com.clipverse.app.data.repository.VideoRepository
import com.clipverse.app.feature.profile.ProfileScreen
import com.clipverse.app.feature.safe.VideoPrivacySheet
import com.clipverse.app.feature.shorts.CommentsSheet
import com.clipverse.app.feature.upload.UploadScreen
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/** The pages of Safe Mode with a pretended login and a pretended database. SHOTS_OUT = a folder for pictures.
 *  Only with UI_TEST=1 and one test per run (gradle ... --tests "*LoggedInScreensTest.comments"): Compose keeps its clock for the whole process. */
@RunWith(RobolectricTestRunner::class)
class LoggedInScreensTest {
    private val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }
    private val now = System.currentTimeMillis()
    private fun c(uid: String, name: String, text: String, min: Int, re: String = "") = CvComment(uid, name, text, now - min * 60_000L, re, listOf("me"))
    private val talk = listOf(c("a", "Hina", "Kitna pyara dress hai! 😍", 50), c("b", "Bilal", "Apna number do na", 40), c("x", "stranger", "tum bohot badsurat ho", 30), c("d", "Ayesha", "Which shop is this from?", 20), c("me", "Sara Khan", "Thank you! From Liberty market", 10), c("k", "someone", "you are a bitch", 8))
    private fun v(doc: String, a: Audience, title: String, cm: CommentRule = CommentRule.EVERYONE, owner: String = "me") = ShortVideo(VideoPlace.id(a, owner, doc), "https://example.invalid/$doc.mp4", title, title, if (owner == "me") "Sara Khan" else "Hina", owner, 1240, listOf("a", "b"), talk, "", now - 3_600_000, commentRule = cm)
    private val public = listOf(v("p1", Audience.EVERYONE, "My Eid look"), v("p2", Audience.EVERYONE, "Mehndi night", CommentRule.OFF)); private val followers = listOf(v("f1", Audience.FOLLOWERS, "Family dance")); private val onlyMe = listOf(v("m1", Audience.ONLY_ME, "Just for me"))
    val asked = ArrayList<String>()

    @Suppress("UNCHECKED_CAST") private fun <T> nothing(c: Class<T>): T = Proxy.newProxyInstance(c.classLoader, arrayOf(c)) { _, m, _ -> throw UnsupportedOperationException("not in this test: ${m.name}") } as T
    private inner class Videos : VideoRepository by nothing(VideoRepository::class.java) {
        override suspend fun videosNotPublic(owner: String, audience: Audience) = when { owner == "a" && audience == Audience.FOLLOWERS -> listOf(v("x1", Audience.FOLLOWERS, "Only for my followers", owner = "a")).also { asked += "followers of a" }; owner != "me" -> emptyList(); audience == Audience.FOLLOWERS -> followers; else -> onlyMe }
        override suspend fun loadSafe(myUid: String) = SafePrefs(words = listOf("badsurat")); override suspend fun safeOf(uid: String) = SafePublic(true, setOf(com.clipverse.app.core.safe.SafeText.ownPrint("badsurat")))
        override suspend fun saveSafe(myUid: String, p: SafePrefs) = Result.success(Unit).also { asked += "safe ${p.on} ${p.watch}" }
        override suspend fun setSafety(v: ShortVideo, audience: Audience, comments: CommentRule, noDuet: Boolean, noSave: Boolean) = Result.success(VideoPlace.id(audience, v.uid, "new")).also { asked += "set ${v.id} $audience $comments $noDuet" }
        override suspend fun deleteComment(videoId: String, cid: String) = Result.success(Unit).also { asked += "delete $cid" }
        override suspend fun loadShorts(cursor: Any?, pageSize: Int) = com.clipverse.app.data.repository.ShortsPage(public, null, true); override suspend fun loadLongs(cursor: Any?, pageSize: Int) = com.clipverse.app.data.repository.ShortsPage(listOf(v("l1", Audience.EVERYONE, "A long one", owner = "a").copy(type = "long")), null, true)
        override suspend fun loadTrending(limit: Int) = public; override suspend fun getVideo(id: String) = public.firstOrNull { it.id == id }; override suspend fun loadProfileName(uid: String) = "Sara Khan"; override suspend fun loadSavedSounds(myUid: String) = emptyList<com.clipverse.app.data.model.SoundRef>(); override suspend fun countView(videoId: String) {}
        override suspend fun loadFollowing(myUid: String) = setOf("a"); override suspend fun loadBlocked(myUid: String) = emptySet<String>()
    }
    /** a photo as the website keeps it (a drawn face, nobody real) */
    private val face by lazy { val b = com.clipverse.app.feature.glam.GlamArt.lookThumb(com.clipverse.app.feature.glam.Glam.looks[1], 200); "data:image/jpeg;base64," + android.util.Base64.encodeToString(java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray(), android.util.Base64.NO_WRAP) }
    private inner class Profiles : ProfileRepository by nothing(ProfileRepository::class.java) {
        override suspend fun loadUser(uid: String) = ProfileUser(uid, if (uid == "me") "Sara Khan" else "Hina", if (uid == "a") face else "", "", "Mehndi artist from Lahore", false, false, listOf("a"), true); override suspend fun countFollowers(uid: String) = 312L
        override suspend fun videosBy(uid: String) = public; override suspend fun likedBy(uid: String) = emptyList<ShortVideo>(); override suspend fun savedBy(uid: String) = emptyList<ShortVideo>()
        override suspend fun loadRecentUsers(limit: Int) = emptyList<ProfileUser>(); override suspend fun loadNotifications(uid: String) = emptyList<com.clipverse.app.data.model.CvNotification>()
    }
    private inner class Auth : AuthRepository by nothing(AuthRepository::class.java) { override val user = MutableStateFlow<CvUser?>(CvUser("me", "Sara Khan", "sara@example.invalid", null)); override val forcedOut = MutableStateFlow(false); override suspend fun getIdToken(): String? = null }
    private fun pretend(name: String, value: Any) { val f = ServiceLocator::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }; val lazy = f.get(ServiceLocator)!!; lazy.javaClass.getDeclaredField("_value").apply { isAccessible = true }.set(lazy, value) }

    private fun live(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS); Thread.sleep(12) } }
    @org.junit.Before fun alone() = assumeTrue(System.getenv("UI_TEST") != null)
    private fun open(size: String = "w393dp-h852dp-420dpi", loggedIn: Boolean = true, content: @Composable () -> Unit): ComponentActivity {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware"); ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16)); RuntimeEnvironment.setQualifiers("+$size")
        ServiceLocator.init(RuntimeEnvironment.getApplication()); runCatching { com.google.firebase.FirebaseApp.initializeApp(RuntimeEnvironment.getApplication()) }
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(RuntimeEnvironment.getApplication()).components { add(com.clipverse.app.core.util.DataUrlMapper()) }.allowHardware(false).crossfade(false).build())
        pretend("auth", Auth().also { if (!loggedIn) it.user.value = null }); pretend("videos", Videos()); pretend("profiles", Profiles())
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get(); a.setContent { ClipVerseTheme { content() } }; live(1800); return a
    }
    private fun shot(name: String, w: Window) { val v = w.decorView; if (v.width == 0) return; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); PixelCopy.request(w, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper(); File(out ?: return, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }; println("SHOT $name ${v.width}x${v.height}") }
    private fun top(a: ComponentActivity): Window = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window ?: a.window

    // ---- find and touch things like a finger, through the screen reader's tree
    private fun nodes(w: Window): List<Pair<String, android.graphics.Rect>> {
        val found = ArrayList<Pair<String, android.graphics.Rect>>()
        fun walk(v: View) {
            if (v.javaClass.name.endsWith("AndroidComposeView")) {
                val owner = (v as androidx.compose.ui.node.RootForTest).semanticsOwner
                fun sem(n: androidx.compose.ui.semantics.SemanticsNode) {
                    val r = n.boundsInWindow; val t = (n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString(" ") { it.text }.orEmpty() + " " + n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }?.joinToString(" ").orEmpty() + " " + n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.EditableText) { null }?.text.orEmpty()).trim()
                    if (t.isNotEmpty()) found += t to android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()); n.children.forEach(::sem)
                }
                sem(owner.unmergedRootSemanticsNode)
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(w.decorView); return found
    }
    private fun texts(w: Window) = nodes(w).map { it.first }
    private fun tap(w: Window, text: String, last: Boolean = false) {
        val all = nodes(w).filter { it.first == text }.ifEmpty { nodes(w).filter { text in it.first } }; assertTrue("\"$text\" is on the page: ${texts(w)}", all.isNotEmpty()); val r = (if (last) all.last() else all.first()).second
        val t = android.os.SystemClock.uptimeMillis(); for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { w.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, a, r.exactCenterX(), r.exactCenterY(), 0)); ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS) }; live(900)
    }

    /** The whole app opens and every tab works, with and without a login (this run found a crash at the start once). */
    private fun walk(loggedIn: Boolean) {
        val a = open(loggedIn = loggedIn) { com.clipverse.app.core.navigation.AppNavigation() }
        val n = if (loggedIn) "in" else "out"; shot("app_${n}_0", a.window); println("SHOT texts ${texts(a.window)}")
        for (t in listOf("Home", "Upload", "Verse Book", "My Verse", "My World")) if (texts(a.window).any { it == t }) { tap(a.window, t, true); live(900); shot("app_${n}_" + t.replace(" ", ""), top(a)); println("SHOT $t: ${texts(top(a)).take(30)}"); if (top(a) !== a.window) ShadowDialog.getLatestDialog()?.dismiss() }
    }
    @Test fun followersVideosAreInFollowing() {
        val a = open { com.clipverse.app.core.navigation.AppNavigation() }; assertEquals("nothing is asked before somebody looks", emptyList<String>(), asked); assertTrue(texts(a.window).none { "Only for my followers" in it })
        tap(a.window, "Following"); live(900); shot("app_following", a.window); assertEquals(listOf("followers of a"), asked); assertTrue("${texts(a.window)}", texts(a.window).any { "Only for my followers" in it })
        tap(a.window, "For You"); assertTrue(texts(a.window).none { "Only for my followers" in it }); tap(a.window, "Following"); assertEquals("not asked twice", listOf("followers of a"), asked)
    }
    /** The round photo of the creator is above the like button; the plus follows and goes away, the photo opens the profile. */
    @Test fun photoOfTheCreator() {
        for ((n, size) in listOf("high" to "w393dp-h852dp-420dpi", "low" to "w320dp-h568dp-320dpi")) {
            var opened = 0; var follow = 0; var mine by androidx.compose.runtime.mutableStateOf(false); var on by androidx.compose.runtime.mutableStateOf(false)
            val a = open(size) { com.clipverse.app.feature.shorts.ShortPage(video = public[0].copy(uid = if (mine) "me" else "a", user = "Hina"), player = null, isCurrent = true, portrait = true, buffering = false, failed = false, paused = false, liked = false, likeCount = 6570, commentCount = 192,
                canFollow = !mine, isFollowing = on, onTogglePause = {}, onDoubleTapLike = {}, onLikeButton = {}, onFollow = { follow++; on = true }, onComments = {}, onShare = {}, onUserClick = { opened++ }) }
            live(900); shot("creator_${n}_1", a.window); val all = nodes(a.window); fun at(t: String) = all.first { it.first == t }.second
            assertTrue("the photo is above the heart", at("Profile of Hina").bottom <= at("Like").top + 8); assertTrue("on the screen", at("Profile of Hina").top >= 0); assertTrue("the plus is on the photo", at("Follow").top < at("Profile of Hina").bottom)
            tap(a.window, "Profile of Hina"); assertEquals(1, opened); assertEquals(0, follow)
            val r = at("Follow"); val t = android.os.SystemClock.uptimeMillis(); for (k in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, k, r.exactCenterX(), r.exactCenterY(), 0)); ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS) }; live(350)
            assertEquals(1, follow); assertEquals("only the plus was touched", 1, opened); shot("creator_${n}_2", a.window); assertTrue("a tick for a moment ${texts(a.window)}", "Following" in texts(a.window)); live(2600); assertTrue("then it is gone ${texts(a.window)}", texts(a.window).none { it == "Following" || it == "Follow" }); shot("creator_${n}_3", a.window)
            on = false; live(700); assertTrue("not followed any more: the plus is back", "Follow" in texts(a.window)); mine = true; live(700); assertTrue("my own video has no plus", texts(a.window).none { it == "Follow" }); a.finish(); live(300)
        }
    }
    @Test fun appLoggedOut() = walk(false)
    @Test fun appLoggedIn() = walk(true)

    @Test fun profile() {
        val a = open { ProfileScreen() }; shot("in_1_profile", a.window); val t = texts(a.window); println("SHOT texts $t"); assertTrue("$t", t.any { "Sara Khan" in it })
        // the three dots of my newest video, then its privacy; and the way to Safe Mode in the menu above
        tap(a.window, "⋮", true); shot("in_2_video_menu", top(a)); println("SHOT texts ${texts(top(a))}"); assertTrue(texts(top(a)).any { "Privacy" in it } && texts(top(a)).any { "Delete video" in it }); tap(top(a), "Close")
        tap(a.window, "⋮"); shot("in_2b_profile_menu", top(a)); tap(top(a), "Safe Mode"); live(800); shot("in_2c_safe", top(a)); assertTrue("${texts(top(a))}", texts(top(a)).any { "Turn on Safe Mode" in it })
        tap(top(a), "Turn on Safe Mode"); shot("in_2d_safe_on", top(a)); assertEquals(listOf("safe true FOLLOWERS"), asked)
    }
    @Test fun privacySheet() {
        var changed: ShortVideo? = null; val a = open { VideoPrivacySheet(public[0], { changed = it }, {}) }; live(600); shot("in_3_privacy", top(a)); tap(top(a), "Followers"); shot("in_4_privacy_followers", top(a)); tap(top(a), "Save"); println("SHOT asked $asked ${changed?.id}")
        assertEquals(listOf("set p1 FOLLOWERS EVERYONE false"), asked); assertEquals("followers~me~new", changed?.id)
    }
    @Test fun comments() {
        val a = open { CommentsSheet(public[0], true, "me", { _, _ -> }, {}, {}, {}) }; live(900); shot("in_5_comments", top(a)); val t = texts(top(a)); println("SHOT texts $t")
        assertTrue("$t", t.any { "Kitna pyara" in it } && t.none { "bitch" in it || "badsurat" in it || "number do" in it }); assertTrue("the owner is told: $t", t.any { "3" in it && "idden" in it })
        val h = t.first { "idden" in it }; tap(top(a), h); shot("in_6_comments_hidden", top(a)); val u = texts(top(a)); assertTrue("$u", u.any { "badsurat" in it })
    }
    @Test fun commentsOfOthers() {
        val a = open { CommentsSheet(v("q", Audience.EVERYONE, "Dress", CommentRule.FOLLOWERS, "z"), true, "me", { _, _ -> }, {}, {}, {}) }; live(900); shot("in_7_comments_closed", top(a)); println("SHOT texts ${texts(top(a))}")
        assertTrue(texts(top(a)).none { "idden" in it })
    }
    @Test fun upload() { val a = open("w393dp-h1000dp-420dpi") { UploadScreen(onOpenShorts = {}) }; live(2500); shot("in_8_upload", a.window); println("SHOT texts ${texts(a.window)}") }
}
