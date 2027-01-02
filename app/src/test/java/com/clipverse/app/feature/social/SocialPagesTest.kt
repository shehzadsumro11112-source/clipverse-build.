package com.clipverse.app.feature.social

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.find.PeoplePool
import com.clipverse.app.core.find.Person
import com.clipverse.app.core.find.VideoPool
import com.clipverse.app.core.navigation.AppNavigation
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.Audience
import com.clipverse.app.data.model.Chat
import com.clipverse.app.data.model.Chats
import com.clipverse.app.data.model.CvNotification
import com.clipverse.app.data.model.CvUser
import com.clipverse.app.data.model.Msg
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.SafePrefs
import com.clipverse.app.data.model.SafePublic
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.repository.AuthRepository
import com.clipverse.app.data.repository.ChatRepository
import com.clipverse.app.data.repository.ProfileRepository
import com.clipverse.app.data.repository.ShortsPage
import com.clipverse.app.data.repository.VideoRepository
import com.clipverse.app.feature.chat.ChatHub
import com.clipverse.app.feature.chat.ChatScreen
import com.clipverse.app.feature.chat.ChatTime
import com.clipverse.app.feature.chat.InboxScreen
import com.clipverse.app.feature.chat.onlyEmoji
import com.clipverse.app.feature.chat.videoLink
import com.clipverse.app.feature.people.PeopleScreen
import com.clipverse.app.feature.search.SearchScreen
import com.clipverse.app.feature.search.TagScreen
import com.clipverse.app.feature.shorts.VideoActs
import com.clipverse.app.feature.shorts.VideoSaver
import com.clipverse.app.feature.shorts.VideoSheet
import com.clipverse.app.feature.sounds.SoundApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Search, hashtags, messages, followers and the sheet of a video, with pretended services.
 * Only with UI_TEST=1 and one test per run (Compose keeps its clock for the whole process). SHOTS_OUT = a folder for pictures.
 */
@RunWith(RobolectricTestRunner::class)
class SocialPagesTest {
    private val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }
    private val done = ArrayList<String>(); private val now = System.currentTimeMillis(); private val user = MutableStateFlow<CvUser?>(CvUser("me", "Sara Khan", "sara@example.invalid", null))
    private val names = listOf("Hina Malik", "Ali Raza", "Ayesha", "Bilal Ahmed", "Zoya", "Usman Tariq", "Noor", "Fatima Noor", "Hamza", "Khansa")
    private fun uid(i: Int) = "user$i"
    private val words = listOf("Mehndi night 🌿 #mehndi #eid", "Chicken biryani in 20 minutes #recipe #cooking", "Six off the last ball! #cricket", "My Eid look #eid #fashion", "Rainy day in Karachi #karachi", "Cat vs cucumber 😂 #funny #cat", "Chai and a good book", "Easy eye makeup #makeup #eid", "Sunset at Clifton beach #karachi #sunset", "New trick with the ball #football")
    private val videos = (1..24).map { i ->
        val w = words[(i - 1) % 10]; ShortVideo("clip$i", "https://video.clipverse.click/${"%08d".format(i)}-0000-0000-0000-000000000000/play_720p.mp4", w, if (i % 3 == 0) w.substringBefore(" #") else "", names[i % 10], uid(i % 10), (i * 791L) % 9000, List(i * 3 % 40) { "l$it" }, emptyList(), "", now - i * 5 * 3600_000L, type = if (i % 8 == 0) "long" else "short", duration = if (i % 8 == 0) 184 else 22)
    }

    @Suppress("UNCHECKED_CAST") private fun <T> nothing(c: Class<T>): T = Proxy.newProxyInstance(c.classLoader, arrayOf(c)) { _, m, _ -> throw UnsupportedOperationException("not in this test: ${m.name}") } as T
    private inner class Videos : VideoRepository by nothing(VideoRepository::class.java) {
        override suspend fun loadShorts(cursor: Any?, pageSize: Int) = ShortsPage(videos.filter { it.type == "short" }, null, true); override suspend fun loadLongs(cursor: Any?, pageSize: Int) = ShortsPage(videos.filter { it.type == "long" }, null, true)
        override suspend fun loadNewest(cursor: Any?, pageSize: Int) = ShortsPage(videos, null, true); override suspend fun loadTop(limit: Int) = videos.sortedByDescending { it.views }.take(limit); override suspend fun videosWithTag(tag: String, limit: Int) = emptyList<ShortVideo>()
        override suspend fun loadTrending(limit: Int) = videos.filter { it.type == "long" }; override suspend fun getVideo(id: String) = videos.firstOrNull { it.id == id }; override suspend fun loadProfileName(uid: String) = "Sara Khan"
        override suspend fun loadFollowing(myUid: String) = setOf(uid(1), uid(2), uid(3), uid(4)); override suspend fun loadBlocked(myUid: String) = setOf(uid(9)); override suspend fun videosNotPublic(owner: String, audience: Audience) = emptyList<ShortVideo>()
        override suspend fun setLike(videoId: String, uid: String, like: Boolean) = ok("like $videoId $like"); override suspend fun setFollow(myUid: String, targetUid: String, follow: Boolean) = ok("follow $targetUid $follow"); override suspend fun setSave(videoId: String, uid: String, save: Boolean) = ok("save $videoId $save")
        override suspend fun setBlocked(myUid: String, target: String, block: Boolean) = ok("block $target $block"); override suspend fun reportVideo(videoId: String, owner: String, by: String, reason: String) = ok("report $videoId $reason"); override suspend fun countView(videoId: String) {}
        override suspend fun notify(to: String, from: String, fromName: String, type: String, videoId: String, text: String) { done += "notify $to $type" }
        override suspend fun loadSavedSounds(myUid: String) = emptyList<com.clipverse.app.data.model.SoundRef>(); override suspend fun loadSafe(myUid: String) = SafePrefs(); override suspend fun safeOf(uid: String) = SafePublic(); override suspend fun saveSafe(myUid: String, p: SafePrefs) = ok("safe ${p.chat} ${p.save}")
        private fun ok(t: String): Result<Unit> { done += t; return Result.success(Unit) }
    }
    private fun person(i: Int) = Person(uid(i), names[i], "https://face.invalid/$i", i % 4 == 0, listOf("Mehndi artist from Lahore", "", "Cricket is life 🏏", "Food and travel")[i % 4])
    private inner class Profiles : ProfileRepository by nothing(ProfileRepository::class.java) {
        override suspend fun loadUser(uid: String): ProfileUser { val i = uid.removePrefix("user").toIntOrNull(); return ProfileUser(uid, if (i != null) names[i] else "Sara Khan", if (i != null) "https://face.invalid/$i" else "", "", if (i != null) person(i).bio else "", i == 4, false, if (i == 1) listOf("me") else emptyList(), true) }
        override suspend fun countFollowers(uid: String) = 1284L; override suspend fun videosBy(uid: String) = (videos + ofMine).filter { it.uid == uid }; override suspend fun likedBy(uid: String) = emptyList<ShortVideo>(); override suspend fun savedBy(uid: String) = emptyList<ShortVideo>()
        override suspend fun loadRecentUsers(limit: Int) = (0..9).map { loadUser(uid(it)) }; override suspend fun loadNotifications(uid: String) = emptyList<CvNotification>(); override suspend fun peopleNamed(start: String) = emptyList<Person>()
        override suspend fun followersOf(uid: String) = (0..9).map(::person); override suspend fun followedBy(uid: String) = (1..4).map(::person)
        override suspend fun ensureProfile(uid: String) = false; override suspend fun membersSoFar() = 33L; override suspend fun member(uid: String, mine: Boolean) = 34L to 1_798_286_400_000L
    }
    private inner class Auth : AuthRepository by nothing(AuthRepository::class.java) { override val user = this@SocialPagesTest.user; override val forcedOut = MutableStateFlow(false); override suspend fun getIdToken(): String? = null }

    // ---- a small pretended database of messages
    private fun chat(i: Int, last: String, min: Long, unread: Int = 0, ok: Boolean = true, by: String = uid(i), kind: String = "t", notSeen: Int = 0, wait: Int = 1) = Chat(Chats.id("me", uid(i)), uid(i), if (ok) uid(i) else by, if (ok) setOf("me", uid(i)) else setOf(by), unread, notSeen, "last$i", by, last, kind, now - min * 60_000, wait)
    private val chats = MutableStateFlow(listOf(chat(1, "Haha yes! See you tomorrow 😂", 2, 2), chat(2, "", 48, kind = "v"), chat(3, "Thank you so much", 60 * 26, by = "me"), chat(4, "Message deleted", 60 * 24 * 4, kind = "x"), chat(6, "Hello dear", 12, 1, ok = false), chat(9, "I am blocked", 3, 4), chat(7, "Hi", 60 * 30, by = "me", ok = false, notSeen = 3, wait = 3)))
    private val msgs = MutableStateFlow(listOf(
        Msg("m1", uid(1), "Salam! Your mehndi video is so pretty 😍", "", now - 26 * 3600_000L), Msg("m2", "me", "Walaikum salam, thank you!", "", now - 26 * 3600_000L + 60_000, setOf(uid(1))), Msg("m3", "me", "", "clip1", now - 26 * 3600_000L + 90_000),
        Msg("m4", uid(1), "Can you teach me the pattern on the back of the hand? I tried it three times and it never looks like yours. Which cone do you use?", "", now - 40 * 60_000), Msg("m5", "me", "Of course! Come on Sunday 🌿", "", now - 38 * 60_000), Msg("m6", uid(1), "❤️", "", now - 3 * 60_000), Msg("m7", uid(1), "", "gone", now - 150_000), Msg("m8", uid(1), "Haha yes! See you tomorrow 😂", "", now - 120_000)))
    private inner class Talk : ChatRepository by nothing(ChatRepository::class.java) {
        override fun chats(me: String): Flow<List<Chat>> = chats; override fun chat(me: String, other: String): Flow<Chat?> = chats.map { l -> l.firstOrNull { it.other == other } }
        override fun messages(id: String, count: Int): Flow<List<Msg>> = msgs.map { l -> if (id == Chats.id("me", uid(1))) l else if (id == Chats.id("me", uid(6))) listOf(Msg("r1", uid(6), "Hello dear, send me money", "", now - 13 * 60_000), Msg("r2", uid(6), "you bitch", "", now - 12 * 60_000)) else if (id == Chats.id("me", uid(7))) (1..3).map { Msg("w$it", "me", "Hi $it", "", now - 60 * 60_000L * (4 - it)) } else emptyList() }
        override suspend fun send(me: String, other: String, chat: Chat?, text: String, video: String): Result<String> {
            done += "send $other [$text] [$video]"; val id = "n${done.size}"; if (other == uid(1)) msgs.value = msgs.value + Msg(id, me, text, video, System.currentTimeMillis())
            val c = Chat(Chats.id(me, other), other, me, chat?.ok ?: setOf(me), 0, 1, id, me, text, if (video.isEmpty()) "t" else "v", System.currentTimeMillis(), 1); chats.value = chats.value.filter { it.other != other } + c; return Result.success(id)
        }
        override suspend fun accept(me: String, id: String): Result<Unit> { done += "accept $id"; chats.value = chats.value.map { if (it.id == id) it.copy(ok = it.ok + me) else it }; return Result.success(Unit) }
        override suspend fun read(me: String, id: String) { done += "read $id"; chats.value = chats.value.map { if (it.id == id) it.copy(unread = 0) else it } }
        override suspend fun heart(me: String, id: String, msg: String, on: Boolean): Result<Unit> { done += "heart $msg $on"; msgs.value = msgs.value.map { if (it.id == msg) it.copy(hearts = if (on) it.hearts + me else it.hearts - me) else it }; return Result.success(Unit) }
        override suspend fun takeBack(me: String, chat: Chat, msg: Msg): Result<Unit> { done += "back ${msg.id}"; msgs.value = msgs.value.filter { it.id != msg.id }; return Result.success(Unit) }
        override suspend fun clear(me: String, id: String): Result<Unit> { done += "clear $id"; chats.value = chats.value.map { if (it.id == id) it.copy(goneAt = System.currentTimeMillis() + 1000) else it }; return Result.success(Unit) }
        override suspend fun report(me: String, other: String, id: String, reason: String, words: String): Result<Unit> { done += "report $other $reason ($words)"; return Result.success(Unit) }
    }
    // ---- the Creator Earning Program
    private var ofMine = listOf<ShortVideo>()
    private var apps = listOf(com.clipverse.app.data.repository.CreatorApplication("user1", "Ali Raza", "923001234567", "pending", 812, 15400, at = now), com.clipverse.app.data.repository.CreatorApplication("user2", "Ayesha", "447700900123", "approved", 2210, 90300, 37.5, now - 1000)); private var payouts = false; private var bank: com.clipverse.app.core.pay.BankDetails? = null
    private inner class Money : com.clipverse.app.data.repository.EarningsRepository {
        private fun ok(t: String): Result<Unit> { done += t; return Result.success(Unit) }
        override suspend fun mine(uid: String) = apps.firstOrNull { it.uid == uid }; override suspend fun apply(a: com.clipverse.app.data.repository.CreatorApplication): Result<Unit> { apps = apps + a; return ok("apply ${a.name} ${a.whatsapp} ${a.followers} ${a.views}") }
        override suspend fun open() = payouts; override suspend fun bank(uid: String) = bank; override suspend fun saveBank(uid: String, b: com.clipverse.app.core.pay.BankDetails): Result<Unit> { bank = b; return ok("bank $uid $b") }; override suspend fun removeBank(uid: String): Result<Unit> { bank = null; return ok("no bank") }
        override suspend fun applications() = apps; override suspend fun setOpen(on: Boolean): Result<Unit> { payouts = on; return ok("open $on") }; override suspend fun setStatus(uid: String, status: String): Result<Unit> { apps = apps.map { if (it.uid == uid) it.copy(status = status) else it }; return ok("$uid $status") }
        override suspend fun setMoney(uid: String, money: Double): Result<Unit> { apps = apps.map { if (it.uid == uid) it.copy(money = money) else it }; return ok("$uid $money") }
    }
    private fun pretend(name: String, value: Any) { val f = ServiceLocator::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }; val lazy = f.get(ServiceLocator)!!; lazy.javaClass.getDeclaredField("_value").apply { isAccessible = true }.set(lazy, value) }

    /** drawn pictures instead of the internet: a colourful scene for a video, a simple face for a person */
    private fun paint(url: String): Bitmap {
        val n = url.filter { it.isDigit() }.take(8).trimStart('0').toIntOrNull() ?: 0; val face = "face" in url; val w = if (face) 160 else 300; val h = if (face) 160 else 420; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val hue = n * 47f % 360
        fun col(d: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf((hue + d) % 360, s, v))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w * .6f, h.toFloat(), col(0f, .55f, .95f), col(60f, .7f, .35f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        p.color = col(180f, .25f, 1f); if (face) { c.drawOval(RectF(48f, 34f, 112f, 112f), p); c.drawOval(RectF(24f, 112f, 136f, 220f), p) } else { c.drawCircle(w * .72f, h * .22f, 34f, p); p.color = col(200f, .6f, .3f); c.drawOval(RectF(-60f, h * .62f, w * .8f, h * 1.3f), p); p.color = col(230f, .5f, .5f); c.drawOval(RectF(w * .4f, h * .7f, w * 1.5f, h * 1.4f), p) }
        return b
    }
    private fun live(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS); Thread.sleep(12) } }
    @org.junit.Before fun alone() = assumeTrue(System.getenv("UI_TEST") != null)
    private var hub: Job? = null
    private fun open(size: String = NORMAL, font: Float = 1f, hubToo: Boolean = true, content: @Composable () -> Unit): ComponentActivity {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware"); ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16)); RuntimeEnvironment.setQualifiers("+$size"); RuntimeEnvironment.setFontScale(font)
        val app = RuntimeEnvironment.getApplication(); ServiceLocator.init(app); runCatching { com.google.firebase.FirebaseApp.initializeApp(app) }
        coil.Coil.setImageLoader(ImageLoader.Builder(app).components { add(com.clipverse.app.core.util.DataUrlMapper()); add(Fetcher.Factory<android.net.Uri> { data, options, _ -> Fetcher { DrawableResult(BitmapDrawable(options.context.resources, paint(data.toString())), false, DataSource.MEMORY) } }) }.allowHardware(false).crossfade(false).build())
        pretend("auth", Auth()); pretend("videos", Videos()); pretend("profiles", Profiles()); pretend("chats", Talk()); pretend("earnings", Money()); VideoPool.clear(); PeoplePool.clear()
        if (hubToo) { hub?.cancel(); hub = CoroutineScope(Dispatchers.Main.immediate).launch { ChatHub.watch(user.value?.uid) } }
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get(); a.setContent { ClipVerseTheme { Box(Modifier.fillMaxSize().background(CvColors.Background)) { content() } } }; live(1600); return a
    }
    private fun shot(name: String, w: Window) { val v = w.decorView; if (v.width == 0 || out == null) return; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); PixelCopy.request(w, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS); File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun top(a: ComponentActivity): Window = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window ?: a.window
    private class Node(val text: String, val r: android.graphics.Rect, val n: SemanticsNode)
    private fun nodes(w: Window): List<Node> {
        val found = ArrayList<Node>()
        fun walk(v: View) {
            if (v is androidx.compose.ui.node.RootForTest) {
                fun sem(n: SemanticsNode) {
                    val r = n.boundsInWindow; val t = (n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty() + " " + n.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty() + " " + n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()).trim()
                    if (t.isNotEmpty() || n.config.getOrNull(SemanticsActions.SetText) != null) found += Node(t, android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()), n); n.children.forEach(::sem)
                }
                sem(v.semanticsOwner.unmergedRootSemanticsNode)
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(w.decorView); return found
    }
    private fun texts(w: Window) = nodes(w).map { it.text }.filter { it.isNotEmpty() }
    private fun find(w: Window, text: String, last: Boolean = false): android.graphics.Rect { draw(w); live(150); if (nodes(w).none { text in it.text && !it.r.isEmpty }) { live(500); draw(w); live(200) }; val seen = nodes(w).filter { !it.r.isEmpty }; val all = seen.filter { it.text == text }.ifEmpty { seen.filter { text in it.text } }; assertTrue("\"$text\" is on the page: ${texts(w)}", all.isNotEmpty()); return (if (last) all.last() else all.first()).r }
    private fun press(w: Window, x: Float, y: Float, hold: Long = 0) {
        val t = android.os.SystemClock.uptimeMillis(); w.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)); if (hold > 0) live(hold) else ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS)
        w.decorView.dispatchTouchEvent(MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis() + 40, MotionEvent.ACTION_UP, x, y, 0)); live(450)
    }
    private fun tap(w: Window, text: String, last: Boolean = false) { val r = find(w, text, last); press(w, r.exactCenterX(), r.exactCenterY()) }
    private fun hold(w: Window, text: String) { val r = find(w, text); press(w, r.exactCenterX(), r.exactCenterY(), 900) }
    private fun type(w: Window, text: String) { val n = nodes(w).first { it.n.config.getOrNull(SemanticsActions.SetText) != null }; n.n.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text)); live(700); draw(w); live(300) }
    /** lists are laid out only when somebody looks at the page */
    private fun draw(w: Window) { val b = Bitmap.createBitmap(w.decorView.width, w.decorView.height, Bitmap.Config.ARGB_8888); PixelCopy.request(w, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS) }
    private fun has(w: Window, vararg t: String) { draw(w); live(100); val all = texts(w); for (x in t) assertTrue("\"$x\" in $all", all.any { x in it }) }

    // ---------------------------------------------------------------- Admin: reports, take a video away, put it back

    private val asked = ArrayList<String>()
    private fun server(answer: (String, org.json.JSONObject?) -> Pair<Int, String> = { _, _ -> 200 to "{\"ok\":true}" }) { com.clipverse.app.feature.admin.AdminApi.call = { path, body -> asked += "$path ${body ?: ""}".trim(); answer(path, body) } }
    private fun gone(i: Int, by: String, why: String) = videos[i].let { v -> org.json.JSONObject().put("id", v.id).put("url", v.url).put("caption", v.caption).put("user", v.user).put("uid", v.uid).put("type", v.type).put("by", by).put("reason", why).put("at", now - 3 * 3600_000L).put("createdAt", v.createdAt) }
    private fun stats() = com.clipverse.app.feature.admin.AdminStats(27, 0, 8, 10, 93, 82, 4933, 0, 357, 67, 93, List(14) { it % 3 }, emptyList(), videos.take(3).map { row(it) }, videos.take(14).map { row(it) }, emptyList(),
        com.clipverse.app.feature.admin.VisitStats(6, 25, 51, 4, 15, 37, listOf(com.clipverse.app.feature.admin.CountryRow("PK", 30)), listOf(com.clipverse.app.feature.admin.VisitRow("PK", true, "TECNO KM4", "5.10.0", now - 60_000, "facebook"), com.clipverse.app.feature.admin.VisitRow("GR", true, "SM-A165F", "5.10.0", now - 90_000)), sources = listOf("facebook" to 9, "whatsapp" to 2)))
    private fun row(v: ShortVideo) = com.clipverse.app.feature.admin.AdminVideoRow(v.caption, v.user, v.type, v.views, v.createdAt, v.id, v)
    private inner class Boss : com.clipverse.app.feature.admin.AdminRepository() {
        var list = com.clipverse.app.feature.admin.together(listOf(
            com.clipverse.app.feature.admin.RawReport("user1_clip3", "video", "clip3", "user3", "Copyright", "", now - 60_000), com.clipverse.app.feature.admin.RawReport("user2_clip3", "video", "clip3", "user3", "Spam or scam", "", now - 120_000),
            com.clipverse.app.feature.admin.RawReport("user4_c_user5_1700000000000", "comment", "clip6", "user5", "Hate or harassment", "you are so ugly", now - 3600_000), com.clipverse.app.feature.admin.RawReport("me_chat_user6", "chat", "", "user6", "Spam or scam", "Hello dear, send me money", now - 7200_000),
            com.clipverse.app.feature.admin.RawReport("user1_clip99", "video", "clip99", "user3", "Other", "", now - 90_000_000)))
        override suspend fun reports() = list.map { r -> r.copy(video = videos.firstOrNull { it.id == r.vid }, ownerName = if (r.kind == "chat") "Noor" else "") }
        override suspend fun settle(r: com.clipverse.app.feature.admin.AdminReport): Result<Unit> { done += "settle ${r.ids}"; list = list.filter { it.ids != r.ids }; return Result.success(Unit) }
        override suspend fun removeComment(r: com.clipverse.app.feature.admin.AdminReport): Result<Unit> { done += "comment ${r.vid} ${r.cid}"; return settle(r) }
    }

    @Test fun adminTogether() {
        val l = Boss().list; assertEquals(listOf("video", "comment", "chat", "video"), l.map { it.kind }); assertEquals(listOf("user1_clip3", "user2_clip3"), l[0].ids); assertEquals(listOf("Copyright", "Spam or scam"), l[0].reasons); assertEquals("user5_1700000000000", l[1].cid)
    }
    @Test fun adminReports() {
        server { path, _ -> if (path == "/removed") 200 to "{\"videos\":[${gone(7, "copyright", "A scene from a film")},${gone(8, "admin", "Spam or scam")}]}" else 200 to "{\"ok\":true}" }
        val boss = Boss(); var opened = ""; val a = open(TALL) { com.clipverse.app.feature.admin.Dashboard(stats(), null, boss, { opened = it }) }; live(900); shot("admin_1", a.window); println("SHOT ${texts(a.window)}")
        has(a.window, "Reports", "4 to look at", "⚑ Copyright, Spam or scam  ·  2 reports", "Comment: you are so ugly", "Chat with @Noor", "This video is gone already", "Taken away", "Copyright check: A scene from a film", "You: Spam or scam")
        tap(a.window, "Watch"); assertEquals("clip3", opened); tap(a.window, "Remove comment"); assertTrue("$done", "comment clip6 user5_1700000000000" in done); has(a.window, "3 to look at")
        // a video: first why, then away
        tap(a.window, "Remove"); val d = top(a); shot("admin_2_why", d); has(d, "Remove this video?", "@Bilal Ahmed: Six off the last ball!", "It breaks the rules of ClipVerse"); val before = asked.size; tap(d, "Remove", last = true); assertEquals("nothing without a reason", before, asked.size)
        tap(d, "Nudity or sexual content"); shot("admin_3_chosen", d); tap(d, "Remove", last = true); live(400); assertTrue("$asked", asked.any { it.startsWith("/remove ") && "\"id\":\"clip3\"" in it && "Nudity" in it && "\"owner\":\"user3\"" in it }); assertEquals("the page is free again", a.window, top(a))
        tap(a.window, "Put back"); live(300); assertTrue("$asked", asked.any { it.startsWith("/restore ") && "clip8" in it })
    }
    @Test fun adminOldServer() {
        server { _, _ -> 404 to "{\"error\":\"not_found\",\"message\":\"Unknown address.\"}" }
        val a = open(TALL) { com.clipverse.app.feature.admin.Dashboard(stats(), null, Boss()) }; live(700); has(a.window, "Update the server first."); tap(a.window, "Remove"); val d = top(a); tap(d, "Copyright"); tap(d, "Remove", last = true); live(300)
        assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast().contains("Update the server first")); assertTrue("the question stays open", top(a) !== a.window)
    }
    @Test fun adminLists() {
        server { _, _ -> 200 to "{\"videos\":[]}" }
        var opened = ""; val boss = Boss().apply { list = emptyList() }; val a = open(TALL) { com.clipverse.app.feature.admin.Dashboard(stats(), null, boss, { opened = it }) }; live(700); has(a.window, "Nothing was reported.", "No video was taken away.")
        down(a, 2600f); shot("admin_4_visitors", a.window); has(a.window, "Came from", "Facebook", "Whatsapp", "from facebook"); down(a, 5200f); shot("admin_5_latest", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Latest uploads", "Show all 14"); tap(a.window, "Chicken biryani"); assertTrue("$opened", opened.startsWith("clip"))
    }
    @Test fun sheetAdmin() {
        server(); val v = videos[0]; var gone = 0; fun acts() = VideoActs(onReport = {}, onBlock = {}, onGone = { gone++ })
        val a = open { VideoSheet(v, acts(), {}) }; live(700); assertTrue("not for everybody ${texts(top(a))}", texts(top(a)).none { "admin" in it })
        com.clipverse.app.core.pro.ProAccess.putAdmin(true)
        try { live(400); shot("sheet_6_admin", top(a)); has(top(a), "Remove (admin)"); tap(top(a), "Remove (admin)"); val d = top(a); has(d, "Remove this video?"); tap(d, "Copyright"); tap(d, "Remove", last = true); live(300); assertEquals(1, gone); assertTrue("$asked", asked.any { it.startsWith("/remove") && "clip1" in it }) } finally { com.clipverse.app.core.pro.ProAccess.putAdmin(false) }
    }
    /** scrolls the page down by so many pixels */
    private fun down(a: ComponentActivity, px: Float) { draw(a.window); var n: SemanticsNode? = null; fun walk(v: View) { if (v is androidx.compose.ui.node.RootForTest) { fun sem(x: SemanticsNode) { if (n == null && x.config.getOrNull(SemanticsActions.ScrollBy) != null && x.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null) n = x; x.children.forEach(::sem) }; sem(v.semanticsOwner.unmergedRootSemanticsNode) }; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }; walk(a.window.decorView); n!!.config[SemanticsActions.ScrollBy].action!!.invoke(0f, px); live(700); draw(a.window); live(300) }
    /** Europe: the line in Settings; nobody else sees it */
    @Test fun settingsEurope() {
        val a = open(TALL) { com.clipverse.app.feature.settings.AppSettingsCards({}, {}, {}) }; live(400); assertTrue(texts(a.window).none { "Ad privacy" in it })
        com.clipverse.app.core.ads.AdConsent.put(canChange = true); try { live(400); shot("settings_europe", a.window); has(a.window, "Ad privacy choices", "Change what you allowed for ads") } finally { com.clipverse.app.core.ads.AdConsent.forget() }
    }
    @Test fun noteFromClipVerse() {
        val n = CvNotification("1", "clipverse", "ClipVerse", "admin", "", "removed your video \"My clip\". Reason: Copyright", false, now); assertEquals("removed your video \"My clip\". Reason: Copyright", n.message); assertEquals("sent you a notification", n.copy(text = "").message)
    }

    // ---------------------------------------------------------------- Search

    @Test fun search() {
        var tag = ""; var who = ""; val a = open { SearchScreen({}, { who = it }, {}, { tag = it }, {}) }; live(600); shot("search_1_start", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Hashtags people use now", "eid", "Popular videos")
        type(a.window, "eid"); shot("search_2_eid", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "#eid", "Videos", "Top")
        type(a.window, "khan"); live(600); shot("search_3_people", a.window); assertTrue("a blocked person is not found ${texts(a.window)}", texts(a.window).none { it == "Khansa" })
        type(a.window, "eid"); type(a.window, "hina"); assertTrue("people are the first thing on the page", find(a.window, "Hina Malik").top in 1 until find(a.window, "@Hina Malik").top); has(a.window, "People", "Hina Malik"); tap(a.window, "Follow"); assertTrue("$done", "follow user0 true" in done && "notify user0 follow" in done); tap(a.window, "Hina Malik"); assertEquals("user0", who)
        tap(a.window, "Videos"); shot("search_4_videos", a.window); type(a.window, "biriani"); live(300); tap(a.window, "Top"); shot("search_5_typo", a.window); has(a.window, "Chicken biryani")
        type(a.window, "zzzz qqq"); live(900); shot("search_6_nothing", a.window); has(a.window, "Nothing found")
        type(a.window, "kara"); tap(a.window, "Hashtags"); shot("search_7_tags", a.window); tap(a.window, "karachi"); assertEquals("karachi", tag)
        type(a.window, ""); live(500); shot("search_8_recent", a.window); has(a.window, "Recent", "hina", "kara"); tap(a.window, "Remove kara"); assertTrue(texts(a.window).none { it == "kara" }); tap(a.window, "Clear all"); assertTrue(texts(a.window).none { it == "Recent" })
        // a video out of the results; the next ones of the list are one swipe away
        type(a.window, "eid"); val r = find(a.window, "Mehndi night"); press(a.window, r.exactCenterX(), r.exactCenterY() - 60); live(900); shot("search_9_viewer", top(a)); println("SHOT ${texts(top(a))}"); has(top(a), "Back", "Like", "Share")
    }
    @Test fun searchSmall() { val a = open(SMALL, 1.3f) { SearchScreen({}, {}, {}, {}, {}) }; live(600); shot("search_s1", a.window); type(a.window, "eid"); shot("search_s2", a.window) }

    @Test fun hashtag() {
        var up = 0; var tag = ""; val a = open { TagScreen("eid", {}, {}, {}, { tag = it }, { up++ }) }; live(600); shot("tag_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "#eid", "Make a video with #eid", "Popular", "New")
        tap(a.window, "New"); shot("tag_2_new", a.window); tap(a.window, "Make a video with #eid"); assertEquals(1, up); assertEquals("eid", com.clipverse.app.feature.search.NextPost.tag)
    }
    @Test fun hashtagEmpty() { val a = open { TagScreen("nothinghere", {}, {}, {}, {}, {}) }; live(600); shot("tag_3_empty", a.window); has(a.window, "No video with #nothinghere yet") }

    // ---------------------------------------------------------------- Add sound

    private val desi = File("../server-add/account-server/public/desi")
    /** the real list of the beats, two sounds of people, and the files that a phone would have got */
    private fun someSounds(vararg here: String) {
        val app = RuntimeEnvironment.getApplication(); app.getSharedPreferences("sounds", 0).edit().clear().commit(); SoundApi.beats = SoundApi.parseBeats(File(desi, "list.json").readText())
        SoundApi.hot = System.currentTimeMillis() to SoundApi.parseHot("""{"items":[{"id":"clip4","url":"https://v.invalid/a.mp4","by":"Bilal Ahmed","uid":"user3","uses":128,"ms":14000},{"id":"cv:bhangra_fire","url":"https://account.clipverse.duckdns.org/desi/bhangra_fire.m4a","by":"Bhangra Fire · ClipVerse Beats","uses":41,"ms":42900},{"id":"clip7","url":"https://v.invalid/b.mp4","by":"Noor","uid":"user6","uses":1,"ms":21000},{"id":"x","url":"javascript:1","by":"bad"}]}""")
        val d = File(app.cacheDir, "sounds").apply { mkdirs() }
        for (n in here) { val u = "https://account.clipverse.duckdns.org/desi/$n.m4a"; val k = java.security.MessageDigest.getInstance("SHA-1").digest(u.toByteArray()).take(10).joinToString("") { "%02x".format(it) }; File(desi, "$n.m4a").copyTo(File(d, "$k.m4a"), true) }
    }
    @Test fun sounds() {
        someSounds("wedding_dhol"); user.value = null; var got: com.clipverse.app.data.model.SoundRef? = null; var closed = 0
        val a = open(hubToo = false) { com.clipverse.app.feature.sounds.SoundSheet({ s, _ -> got = s }, { closed++ }) }; live(2500); val d = top(a); shot("sound_1_you", d); println("SHOT ${texts(d)}"); has(d, "Add sound", "For you", "Desi", "Hot", "Moods", "Saved", "Recent", "My phone", "Search sounds")
        tap(d, "Desi"); live(500); shot("sound_2_desi", d); println("SHOT ${texts(d)}"); has(d, "All", "Hindi songs", "Punjabi songs", "Dhol", "Wedding", "O Re Sanam", "ClipVerse AI Songs · 0:42", "Dhol Bulave"); tap(d, "Punjabi songs"); live(300); shot("sound_2_punjabi", d); has(d, "Dhol Bulave", "Hauli Hauli", "Pair Na Rukde", "Ishq Da Rang"); assertTrue("${texts(d)}", texts(d).none { it == "O Re Sanam" }); tap(d, "Dhol"); live(300); has(d, "Wedding Dhol", "ClipVerse Beats · 0:39"); assertTrue("${texts(d)}", texts(d).none { it == "Dhol Bulave" })
        tap(d, "Wedding Dhol"); live(400); has(d, "Choose part", "Save", "Use"); tap(d, "Choose part"); live(700); shot("sound_3_part", d); has(d, "In your video it begins at 0:09"); val r = find(d, "Begins at 0:09"); press(d, r.left + r.width() * .5f, r.exactCenterY()); live(300); shot("sound_4_part2", d); has(d, "begins at 0:19")
        tap(d, "Save", last = true); live(300); has(d, "Saved"); tap(d, "Use"); live(700); val g = got!!; assertEquals("cv:wedding_dhol", g.id); assertEquals("Wedding Dhol", g.name); assertEquals("Wedding Dhol · ClipVerse Beats", g.by); assertTrue("${g.startMs}", g.startMs in 18500..20500); assertFalse(g.sung)
        tap(d, "Recent"); live(400); shot("sound_5_recent", d); has(d, "Wedding Dhol"); tap(d, "Saved"); live(400); has(d, "Wedding Dhol"); tap(d, "Hot"); live(500); shot("sound_6_hot", d); println("SHOT ${texts(d)}"); has(d, "Original sound", "Bilal Ahmed · 128 videos · 0:14", "Bhangra Fire", "ClipVerse Beats · 41 videos · 0:42", "Noor · 0:21")
        tap(d, "Moods"); live(3000); shot("sound_7_moods", d); println("SHOT ${texts(d)}"); has(d, "Happy", "Try again"); type(d, "dhol"); find(d, "dhol"); assertEquals(0, closed); tap(d, "Close"); assertEquals(1, closed)
    }
    /** low, narrow and with big letters: nothing is cut off */
    @Test fun soundsSmall() {
        someSounds(); val a = open(SMALL, 1.3f, hubToo = false) { com.clipverse.app.feature.sounds.SoundSheet({ _, _ -> }, {}, com.clipverse.app.feature.sounds.SoundTab.DESI) }; live(1200); val d = top(a); tap(d, "Dhol Bulave"); live(300); tap(d, "Choose part"); live(500); shot("sound_s1", d); has(d, "Use", "Choose part"); assertTrue(find(d, "Use").width() > 40)
    }
    @Test fun forYouMix() {
        fun s(k: String, n: Int) = (1..n).map { com.clipverse.app.feature.sounds.Sound("$k$it", "https://x/$k$it", "$k$it", "", "") }
        val l = com.clipverse.app.feature.sounds.forYou(s("b", 18), s("h", 5), s("s", 20), 3, true).map { it.title.first() }.joinToString(""); assertTrue(l, l.startsWith("bhbsbhbs")); assertEquals(9 + 5 + 12, l.length)
        val e = com.clipverse.app.feature.sounds.forYou(s("b", 18), s("h", 5), s("s", 20), 3, false).map { it.title.first() }.joinToString(""); assertTrue(e, e.startsWith("shbshb")); assertEquals(4 + 5 + 12, e.length)
        assertTrue(com.clipverse.app.feature.sounds.desiFirst(java.util.Locale("en", "PK"))); assertTrue(com.clipverse.app.feature.sounds.desiFirst(java.util.Locale("ur", "GB"))); assertFalse(com.clipverse.app.feature.sounds.desiFirst(java.util.Locale.US))
    }
    private fun post(p: (com.clipverse.app.feature.editor.EditProject) -> com.clipverse.app.feature.editor.EditProject): Pair<ComponentActivity, com.clipverse.app.feature.editor.EditorViewModel> {
        val app = RuntimeEnvironment.getApplication(); val dir = com.clipverse.app.feature.editor.EditorFiles.dir(app); val v = File(dir, "video_1.mp4").apply { writeBytes(ByteArray(9)) }; File(dir, "music_1.m4a").writeBytes(ByteArray(9))
        com.clipverse.app.feature.editor.EditorFiles.saveDraft(app, p(com.clipverse.app.feature.editor.EditProject(v.path, 21_000, 720, 1280, listOf(com.clipverse.app.feature.editor.Segment(0, 21_000)), type = "short")))
        val vm = com.clipverse.app.feature.editor.EditorViewModel(app); vm.continueDraft(); live(900); vm.goDetails(); val a = open(hubToo = false) { com.clipverse.app.feature.upload.UploadScreen(onOpenShorts = {}, vm = vm) }; live(700); return a to vm
    }
    /** the post page: a sound is chosen, what is said when it does not come, and the two sliders when it is there */
    @Test fun postSound() {
        someSounds("wedding_dhol"); val (a, vm) = post { it }; shot("post_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Add sound", "Preview", "Post to ClipVerse")
        tap(a.window, "Add sound"); live(1500); val d = top(a); assertTrue(d !== a.window); tap(d, "Desi"); live(400); tap(d, "Dhol"); live(300); tap(d, "Wedding Dhol"); live(300); tap(d, "Use"); live(2500); shot("post_2", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Wedding Dhol", "Song"); assertEquals("cv:wedding_dhol", vm.request()!!.project.soundId); assertEquals(1f, vm.project!!.videoVolume)
        vm.useSound(com.clipverse.app.data.model.SoundRef("x", "https://v.invalid/none.mp4", "Bilal")); live(2500); shot("post_2_failed", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "could not be downloaded", "Try again", "Post without it"); assertTrue(vm.request() == null)
        tap(a.window, "Post without it"); live(300); assertTrue(texts(a.window).none { "could not be" in it }); assertTrue(vm.request() != null); a.finish(); live(200)
        val app = RuntimeEnvironment.getApplication(); val m = File(com.clipverse.app.feature.editor.EditorFiles.dir(app), "music_1.m4a").path
        val (b, w) = post { it.copy(musicPath = m, musicName = "Wedding Dhol", videoVolume = 0f, soundId = "cv:wedding_dhol", soundUrl = "https://x/a.m4a", soundBy = "Wedding Dhol · ClipVerse Beats") }; shot("post_3_song", b.window); println("SHOT ${texts(b.window)}"); has(b.window, "Wedding Dhol", "Song", "Video", "100%", "0%"); assertEquals("cv:wedding_dhol", w.request()!!.project.soundId); assertFalse(w.project!!.isPlain)
        tap(b.window, "Remove the sound"); live(300); has(b.window, "Add sound"); assertEquals("", w.project!!.soundId); assertEquals(1f, w.project!!.videoVolume); assertTrue(w.project!!.isPlain); b.finish(); live(200)
        val (f, _) = post { it.copy(musicPath = m, musicName = "Guzarish.mp3") }; shot("post_5_phone", f.window); has(f.window, "Guzarish.mp3", "A famous song can make your video silent"); f.finish(); live(200)
        val (c, _) = post { it.copy(soundId = "ov:1", soundUrl = "https://x/a.mp3", soundBy = "Pani · MumBai Mafia (CC BY 3.0)") }; shot("post_4_editor", c.window); has(c.window, "Pani · MumBai Mafia (CC BY 3.0)"); assertTrue(texts(c.window).none { it == "Add sound" })
    }

    // ---------------------------------------------------------------- Followers

    @Test fun people() {
        var who = ""; val a = open { PeopleScreen("me", "followers", {}, { who = it }) }; live(600); shot("people_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Followers", "Following", "Hina Malik", "Follow back")
        type(a.window, "noor"); assertTrue("${texts(a.window)}", texts(a.window).none { it == "Hina Malik" }); has(a.window, "Fatima Noor"); type(a.window, ""); tap(a.window, "Follow back"); assertTrue("$done", done.any { it.startsWith("follow user") }); tap(a.window, "Following"); live(400); shot("people_2_following", a.window)
        tap(a.window, "Ali Raza"); assertEquals("user1", who)
    }

    // ---------------------------------------------------------------- Messages

    @Test fun inbox() {
        var chat = ""; val a = open { InboxScreen({}, { chat = it }) }; live(500); shot("inbox_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Ali Raza", "Haha yes!", "Sent you a video", "You: Thank you so much", "Message deleted")
        assertTrue("blocked people are not there", texts(a.window).none { "Khansa" in it || "I am blocked" in it }); assertTrue("a stranger is under Requests", texts(a.window).none { it == "Noor" })
        tap(a.window, "Requests"); shot("inbox_2_requests", a.window); has(a.window, "Wants to send you a message"); assertTrue("not the words", texts(a.window).none { "Hello dear" in it }); tap(a.window, "Noor"); assertEquals("user6", chat)
        tap(a.window, "Chats"); live(300); println("SHOT rects ${nodes(a.window).map { it.text to it.r }}"); hold(a.window, "Ali Raza"); shot("inbox_3_menu", top(a)); has(top(a), "Delete chat", "Block Ali Raza", "Report Ali Raza"); tap(top(a), "Delete chat"); has(top(a), "Delete this chat?"); tap(top(a), "Delete", true); live(400); assertTrue("$done", "clear me_user1" in done); assertTrue("${texts(a.window)}", texts(a.window).none { it == "Ali Raza" })
        tap(a.window, "New message"); live(700); shot("inbox_4_new", a.window); has(a.window, "People you follow", "Bilal Ahmed"); type(a.window, "fatima"); live(300); shot("inbox_5_find", a.window); tap(a.window, "Fatima Noor"); assertEquals("user7", chat)
    }
    /** a new message comes in while the list stands at its beginning: the chat is the first one on the screen, not hidden above it */
    @Test fun inboxNewOnTop() {
        chats.value = (0..9).filter { it != 9 }.map { chat(it, "Old words $it", 100L + it) }; val a = open(SMALL) { InboxScreen({}, {}) }; live(500); draw(a.window); assertTrue(find(a.window, "Old words 0").top < find(a.window, "Old words 1").top)
        chats.value = chats.value.map { if (it.other == uid(8)) it.copy(lastText = "I am new", lastAt = System.currentTimeMillis(), unread = 1) else it }; live(500); shot("inbox_8_new_on_top", a.window); val r = find(a.window, "I am new"); assertTrue("$r above ${find(a.window, "Old words 0")}", r.top in 1 until find(a.window, "Old words 0").top)
    }
    @Test fun inboxEmpty() { chats.value = emptyList(); val a = open { InboxScreen({}, {}) }; live(300); shot("inbox_6_empty", a.window); has(a.window, "No messages yet"); user.value = null; live(300); shot("inbox_7_guest", a.window); has(a.window, "Join or log in") }

    @Test fun chat() {
        val a = open { ChatScreen("user1", {}, {}, {}) }; live(900); shot("chat_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Ali Raza", "Can you teach me", "Today", "Of course! Come on Sunday", "This video is not there any more"); assertTrue("read at once: $done", "read me_user1" in done)
        type(a.window, "Bring your cone 🌿"); shot("chat_2_typing", a.window); tap(a.window, "Send"); live(700); assertTrue("$done", "send user1 [Bring your cone 🌿] []" in done); shot("chat_3_sent", a.window); has(a.window, "Bring your cone")
        tap(a.window, "Send", false).also { }; assertEquals("an empty text is not sent", 1, done.count { it.startsWith("send") })
        type(a.window, "https://v.clipverse.click/s/clip5"); tap(a.window, "Send"); live(700); assertTrue("a link becomes the video: $done", "send user1 [] [clip5]" in done); shot("chat_4_video", a.window)
        hold(a.window, "Bring your cone"); shot("chat_5_menu", top(a)); has(top(a), "Copy", "Delete for both"); tap(top(a), "Delete for both"); live(300); assertTrue("$done", done.any { it.startsWith("back n") })
        hold(a.window, "Haha yes!"); tap(top(a), "❤️  Like"); live(300); assertTrue("$done", "heart m8 true" in done); shot("chat_6_heart", a.window)
        tap(a.window, "More"); tap(top(a), "Report Ali Raza"); live(300); shot("chat_7_report", top(a)); tap(top(a), "Threats or insults"); live(400); assertTrue("$done", done.any { it.startsWith("report user1 Threats or insults (") && "See you tomorrow" in it }); has(top(a), "Thank you"); tap(top(a), "Block"); live(400); assertTrue("$done", "block user1 true" in done)
    }
    @Test fun chatRequest() {
        val a = open { ChatScreen("user6", {}, {}, {}) }; live(900); shot("chat_8_request", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "wants to write to you", "Never send money", "This message may be rude"); assertTrue("not told that I read it: $done", done.none { it.startsWith("read") })
        assertTrue("${texts(a.window)}", texts(a.window).none { "bitch" in it }); tap(a.window, "This message may be rude"); assertTrue(texts(a.window).any { "bitch" in it }); tap(a.window, "Yes"); live(600); assertTrue("$done", "accept me_user6" in done); shot("chat_9_accepted", a.window); has(a.window, "Write a message"); assertTrue("$done", "read me_user6" in done)
    }
    @Test fun chatWaiting() { val a = open { ChatScreen("user7", {}, {}, {}) }; live(900); shot("chat_10_waiting", a.window); has(a.window, "You can write again when Fatima Noor answers"); assertTrue(texts(a.window).none { "Write a message" in it }) }
    @Test fun chatNew() { val a = open { ChatScreen("user8", {}, {}, {}) }; live(900); shot("chat_11_new", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Hamza does not follow you", "Write a message"); tap(a.window, "🔥"); live(300); assertTrue("$done", "send user8 [🔥] []" in done) }
    @Test fun chatSmall() { val a = open(SMALL, 1.3f) { ChatScreen("user1", {}, {}, {}) }; live(900); shot("chat_s1", a.window) }

    // ---------------------------------------------------------------- the sheet of a video, the feed, Home, a profile

    @Test fun sheet() {
        val did = ArrayList<String>()
        fun acts() = VideoActs(onBookmark = { did += "bookmark" }, onSaveSound = { did += "sound" }, onSpeed = { did += "speed $it" }, onNotInterested = { did += "no" }, onDuet = { did += "duet" }, onUseSound = { did += "use" }, onReport = { did += "report $it" }, onBlock = { did += "block" }, onPrivacy = { did += "privacy" }, onDelete = { did += "delete" }, onShared = { did += "shared" })
        val a = open { VideoSheet(videos[0], acts(), {}) }; live(900); shot("sheet_1", top(a)); println("SHOT ${texts(top(a))}"); has(top(a), "Send to", "Ali Raza", "Copy link", "Speed", "Save video", "Not interested", "Duet", "Report", "Block"); assertTrue(texts(top(a)).none { "Delete" in it || "Privacy" in it })
        tap(top(a), "Ali Raza"); live(500); assertTrue("$done", "send user1 [] [clip1]" in done); shot("sheet_2_sent", top(a)); has(top(a), "Sent"); tap(top(a), "1.5x"); assertTrue("$did", "speed 1.5" in did); tap(top(a), "Report"); live(300); shot("sheet_3_reasons", top(a)); tap(top(a), "Copyright"); assertTrue("$did", "report Copyright" in did)
    }
    @Test fun sheetMine() { val mine = videos[0].copy(uid = "me", user = "Sara Khan"); val a = open { VideoSheet(mine, VideoActs(onBookmark = {}, onSpeed = {}, onReport = {}, onBlock = {}, onPrivacy = {}, onDelete = {}), {}) }; live(900); shot("sheet_4_mine", top(a)); has(top(a), "Save without logo", "Privacy: Everyone", "Delete video"); assertTrue(texts(top(a)).none { "Report" in it || "Block" in it || "Not interested" in it }) }
    @Test fun sheetNoSave() { val a = open { VideoSheet(videos[0].copy(noSave = true), VideoActs(onReport = {}, onBlock = {}), {}) }; live(700); assertTrue("${texts(top(a))}", texts(top(a)).none { "Save video" in it }); assertFalse(VideoSaver.allowed(videos[0].copy(noSave = true), "me")); assertTrue(VideoSaver.allowed(videos[0].copy(noSave = true, uid = "me"), "me")); assertFalse(VideoSaver.allowed(videos[0].copy(id = "followers~user1~x"), "me")) }

    @Test fun feed() {
        val a = open(hubToo = false) { AppNavigation() }; live(1500); shot("feed_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Search", "Messages", "For You")
        // a finger that stays in the middle opens the sheet, on the edge it plays twice as fast
        val w = a.window.decorView.width.toFloat(); val h = a.window.decorView.height.toFloat(); press(a.window, w / 2, h * .45f, 900); live(500); shot("feed_2_sheet", top(a)); has(top(a), "Save video"); tap(top(a), "Not interested"); live(700); shot("feed_3_next", a.window)
        val t = android.os.SystemClock.uptimeMillis(); a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, w * .06f, h * .4f, 0)); live(900); shot("feed_4_fast", a.window); has(a.window, "2x"); a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + 900, MotionEvent.ACTION_UP, w * .06f, h * .4f, 0)); live(400); assertTrue("${texts(a.window)}", texts(a.window).none { "2x" in it })
        tap(a.window, "Messages"); live(700); shot("feed_5_inbox", a.window); has(a.window, "Chats", "Requests"); tap(a.window, "Ali Raza"); live(900); shot("feed_6_chat", a.window); has(a.window, "Haha yes!"); tap(a.window, "Back"); live(500); tap(a.window, "Back"); live(500); tap(a.window, "Search"); live(700); shot("feed_7_search", a.window); has(a.window, "Popular videos")
    }
    @Test fun home() {
        val a = open(hubToo = false) { AppNavigation() }; tap(a.window, "Home"); live(1500); shot("home_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Search videos, people, #hashtags", "Messages"); tap(a.window, "Search videos, people"); live(600); has(a.window, "Popular videos")
    }
    @Test fun homeSmall() { val a = open(SMALL, 1.3f, hubToo = false) { AppNavigation() }; tap(a.window, "Home"); live(1500); shot("home_s1", a.window) }
    @Test fun profile() {
        val asked = ArrayList<String>(); val a = open { com.clipverse.app.feature.profile.ProfileScreen(uid = "user1", onBack = {}, onChat = { asked += "chat $it" }, onPeople = { u, t -> asked += "$u $t" }) }; live(900); shot("profile_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Message", "Following", "Share")
        tap(a.window, "Message"); tap(a.window, "Followers"); assertEquals(listOf("chat user1", "user1 followers"), asked)
    }
    @Test fun profileMine() { val asked = ArrayList<String>(); val a = open { com.clipverse.app.feature.profile.ProfileScreen(onInbox = { asked += "inbox" }, onPeople = { u, t -> asked += "$u $t" }) }; live(900); shot("profile_2_mine", a.window); tap(a.window, "Messages"); tap(a.window, "Followers"); assertEquals(listOf("inbox", "me followers"), asked) }
    @Test fun safe() { val a = open { com.clipverse.app.feature.safe.SafeModeScreen("me", false, {}, {}, {}) }; live(500); shot("safe_1", a.window); has(a.window, "Allow saving"); tap(a.window, "Turn on Safe Mode"); assertTrue("$done", "safe FOLLOWED false" in done) }

    // ---------------------------------------------------------------- notifications

    private fun allowed(on: Boolean) { val app = org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()); if (on) app.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS) else app.denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS); com.clipverse.app.core.push.DailyNote.pictures = { null } }
    @Test fun notes() {
        allowed(true); val c = RuntimeEnvironment.getApplication(); com.clipverse.app.core.push.PushChannel.ensure(c)
        val a = open { com.clipverse.app.feature.settings.SettingsScreen({}) }; live(500); shot("notes_1_settings", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Messages, likes, comments, followers, new videos, videos for you")
        tap(a.window, "Notifications"); live(700); shot("notes_2_sheet", top(a)); println("SHOT ${texts(top(a))}"); has(top(a), "New videos from people you follow", "Views of my videos", "Videos for you", "See an example")
        tap(top(a), "See an example"); live(600); val nm = org.robolectric.Shadows.shadowOf(c.getSystemService(android.app.NotificationManager::class.java)); println("SHOT ${nm.allNotifications.map { it.extras.getCharSequence("android.title").toString() + " | " + it.extras.getCharSequence("android.text") }}"); assertEquals(1, nm.allNotifications.size)
        tap(top(a), "At most one a day"); live(400); repeat(6) { draw(top(a)); live(300) }; shot("notes_3_off", top(a)); assertFalse(com.clipverse.app.core.push.Notes.on(c, com.clipverse.app.core.push.Note.PICKS)); assertTrue(texts(top(a)).none { "See an example" in it })
        tap(top(a), "Messages, likes, comments and followers", last = true); live(300); val i = org.robolectric.Shadows.shadowOf(c).nextStartedActivity; assertEquals(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, i.action)
    }
    @Test fun notesGuest() {
        allowed(false); user.value = null; val a = open(SMALL, 1.3f, hubToo = false) { com.clipverse.app.feature.settings.SettingsScreen({}) }; live(500); has(a.window, "Off on this phone"); shot("notes_4_guest_settings", a.window)
        tap(a.window, "Notifications"); live(700); shot("notes_5_guest_sheet", top(a)); println("SHOT ${texts(top(a))}"); has(top(a), "Notifications are off on this phone", "Turn on", "Join ClipVerse to hear about"); assertTrue(texts(top(a)).none { "Views of my videos" in it || "See an example" in it })
    }
    /** a guest who came back after watching a few videos is asked once, and not again after "Not now" */
    @Test fun askGuest() {
        allowed(false); user.value = null; val c = RuntimeEnvironment.getApplication(); ServiceLocator.init(c); val t = com.clipverse.app.core.taste.TasteStore.of(c, null); t.seen.clear(); (1..9).forEach { t.seen["s$it"] = now }
        var a = open(hubToo = false) { com.clipverse.app.core.push.AskGuest(guest = true, free = true) }; live(3600); assertTrue("too early: ${texts(top(a))}", texts(top(a)).none { "something new" in it }); a.finish(); live(200)
        t.seen["s10"] = now; a = open(hubToo = false) { com.clipverse.app.core.push.AskGuest(guest = true, free = true) }; live(3600); shot("notes_6_ask", top(a)); println("SHOT ${texts(top(a))}"); has(top(a), "Want to know when there is something new?", "At most one note a day, never at night"); tap(top(a), "Not now"); live(300); a.finish(); live(200)
        a = open(hubToo = false) { com.clipverse.app.core.push.AskGuest(guest = true, free = true) }; live(3600); assertTrue("asked again at once", texts(top(a)).none { "something new" in it })
    }

    // ---------------------------------------------------------------- earnings and bank details

    private val bankWords = listOf("Withdraw", "bank", "Bank", "IBAN", "JazzCash", "CNIC")
    private fun page(): ComponentActivity = open(hubToo = false) { com.clipverse.app.feature.library.EarningsScreen {} }.also { live(900); draw(it.window) }
    private fun own() { ofMine = listOf(videos[0].copy(id = "mine1", uid = "me", views = 7300, monetized = true)) }
    /** a button that is further down on the page */
    private fun click(w: Window, text: String) { nodes(w).last { it.text == text && it.n.config.getOrNull(SemanticsActions.OnClick) != null }.n.config[SemanticsActions.OnClick].action!!.invoke(); live(500); draw(w); live(200) }
    /** the line number [i] of a form */
    private fun fill(w: Window, i: Int, text: String) { val n = nodes(w).filter { it.n.config.getOrNull(SemanticsActions.SetText) != null }[i]; n.n.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text)); live(300); draw(w); live(150) }

    /** nobody sees a word about banks before the withdrawals are open; the form to apply asks for a name and a WhatsApp number */
    @Test fun earningsClosed() {
        own(); val a = page(); shot("earn_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "$0", "7300 / 5000", "1284 / 500", "Apply", "Points are not money yet"); assertTrue("${texts(a.window)}", texts(a.window).none { t -> t.contains("coming soon", true) || bankWords.any { it in t } || "Rs" in t || "have not started yet" in t })
        tap(a.window, "Apply", last = true); live(500); val d = top(a); shot("earn_2_apply", d); println("SHOT ${texts(d)}"); has(d, "WhatsApp number", "With your country code", "My videos are my own", "We ask for your bank details later"); assertTrue(texts(d).none { "CNIC" in it || "JazzCash" in it })
        fill(d, 0, "Sara Khan"); fill(d, 1, "+92 300-1234567"); tap(d, "My videos are my own"); tap(d, "Apply", last = true); live(500); assertTrue("$done", "apply Sara Khan 923001234567 1284 7300" in done); has(a.window, "Applied ✅")
        apps = apps.map { if (it.uid == "me") it.copy(status = "approved") else it }; a.finish(); live(200); val b = page(); shot("earn_3_approved", b.window); has(b.window, "Approved ✅", "Points are not money yet"); assertTrue("approved, but closed: ${texts(b.window)}", texts(b.window).none { t -> bankWords.any { it in t } })
    }
    @Test fun earningsGuest() { user.value = null; val a = page(); shot("earn_4_guest", a.window); has(a.window, "Log in to see your progress."); assertTrue(texts(a.window).none { t -> bankWords.any { it in t } }) }
    @Test fun earningsOpen() {
        own(); payouts = true; apps = apps + com.clipverse.app.data.repository.CreatorApplication("me", "Sara Khan", "923001234567", "approved", 1284, 7300, 1250.5); val a = page(); shot("earn_5_open", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Withdrawals are open", "$1,250.50", "Withdraw", "Add bank details"); assertTrue(texts(a.window).none { it.contains("coming soon", true) || "not money yet" in it })
        tap(a.window, "Add bank details"); live(500); shot("bank_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Country of the bank", "United States", "Name on the account", "Chase", "never asks for a card number")
        tap(a.window, "Change"); live(500); shot("bank_2_countries", a.window); fill(a.window, 0, "paki"); tap(a.window, "Pakistan"); live(400); has(a.window, "Meezan Bank", "24 characters, starts with PK"); click(a.window, "Save"); shot("bank_3_empty", a.window); has(a.window, "Please write the name on the bank account.", "This is needed."); assertTrue(done.none { it.startsWith("bank") })
        fill(a.window, 0, "Sara Khan"); tap(a.window, "Meezan Bank"); fill(a.window, 2, "pk36 scbl 0000 0011 2345 6703"); live(300); shot("bank_4_wrong", a.window); has(a.window, "This IBAN is not right"); fill(a.window, 2, "pk36 scbl 0000 0011 2345 6702"); click(a.window, "Save")
        assertTrue("$done", done.any { it == "bank me BankDetails(country=PK, name=Sara Khan, bank=Meezan Bank, account=PK36SCBL0000001123456702, code=, swift=)" }); shot("earn_6_saved", a.window); has(a.window, "Meezan Bank ····6702, Pakistan", "Change bank details"); click(a.window, "Remove them"); live(300); tap(top(a), "Remove", last = true); live(500); assertTrue("no bank" in done); has(a.window, "Add bank details")
    }
    /** other countries have other lines */
    @Test fun bankCountries() {
        val a = open(SMALL, 1.3f, hubToo = false) { com.clipverse.app.feature.library.BankForm(com.clipverse.app.core.pay.BankDetails("US", "Jane Doe", "Chase", "000123456789", "021000021"), {}, {}, { Result.success(Unit) }) }; live(500); shot("bank_5_us", a.window); has(a.window, "United States", "Routing number", "Account number", "Wells Fargo"); a.finish(); live(200)
        for ((c, words) in listOf("GB" to listOf("Sort code", "Account number", "Barclays"), "IN" to listOf("IFSC code", "HDFC Bank"), "AE" to listOf("IBAN", "23 characters, starts with AE", "Emirates NBD"), "BD" to listOf("SWIFT / BIC code", "BRAC Bank"), "TO" to listOf("The name of your bank", "SWIFT / BIC code"))) {
            val b = open(hubToo = false) { com.clipverse.app.feature.library.BankForm(com.clipverse.app.core.pay.BankDetails(c, "", "", ""), {}, {}, { Result.success(Unit) }) }; live(400); if (c == "BD" || c == "GB") shot("bank_6_$c", b.window); has(b.window, *words.toTypedArray()); b.finish(); live(150)
        }
        val e = open(hubToo = false) { com.clipverse.app.feature.library.BankForm(com.clipverse.app.core.pay.BankDetails("PK", "Sara Khan", "", ""), {}, {}, { Result.success(Unit) }) }; live(400); tap(e.window, "Easypaisa"); live(300); has(e.window, "Easypaisa number or IBAN", "Like 03001234567"); shot("bank_7_easypaisa", e.window)
    }
    @Test fun adminCreators() {
        bank = com.clipverse.app.core.pay.BankDetails("GB", "Ayesha Noor", "Barclays", "31926819", "601613"); val a = open(hubToo = false) { androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) { com.clipverse.app.feature.admin.CreatorEarnings() } }; live(700); shot("admin_1", a.window); println("SHOT ${texts(a.window)}"); has(a.window, "Closed: nobody sees anything about bank details", "Waiting for you (1)", "812 followers, 15400 views", "Approved creators (1)", "Gets $37.50")
        tap(a.window, "Approve"); live(500); assertTrue("$done", "user1 approved" in done); has(a.window, "Nobody is waiting.", "Approved creators (2)"); tap(a.window, "Set money", last = true); live(400); shot("admin_2_money", top(a)); type(top(a), "52.25"); tap(top(a), "Save"); live(400); assertTrue("$done", "user2 52.25" in done)
        tap(a.window, "Bank details", last = true); live(500); shot("admin_3_bank", top(a)); println("SHOT ${texts(top(a))}"); has(top(a), "Gets $52.25", "United Kingdom", "Sort code", "601613", "31926819", "Copy"); tap(top(a), "Close"); live(300)
        tap(a.window, "Withdrawals"); live(400); shot("admin_4_open", top(a)); has(top(a), "Open withdrawals?"); assertFalse(payouts); tap(top(a), "Open", last = true); live(500); assertTrue("open true" in done); has(a.window, "Open: approved creators can add their bank details"); tap(a.window, "Withdrawals"); live(400); assertTrue("closing needs no question", "open false" in done)
    }

    /** a long text with hashtags after the cut: two lines, "more" opens it, a hashtag can be tapped */
    @Test fun longCaption() {
        val tags = ArrayList<String>(); var paused = 0; val long = "I tried this pattern three times before it worked, so please be patient with yourselves and start with a thin cone #mehndi because the lines dry slowly in winter. Then lemon and sugar, wait four hours and scrape it off gently.\nTell me in the comments which one you like most! #eid #design #handmade #karachi"
        for (size in listOf(NORMAL, SMALL)) {
            tags.clear(); val a = open(size) { com.clipverse.app.feature.shorts.ShortPage(video = videos[0].copy(title = "My new mehndi", caption = long), player = null, isCurrent = true, portrait = true, buffering = false, failed = false, paused = false, liked = false, likeCount = 3, commentCount = 2, canFollow = true, isFollowing = false, onTogglePause = { paused++ }, onDoubleTapLike = {}, onLikeButton = {}, onFollow = {}, onComments = {}, onShare = {}, onTag = { tags += it }) }
            live(400); shot("long_${size.length}_1", a.window); has(a.window, "more"); tap(a.window, "more"); live(400); shot("long_${size.length}_2", a.window); has(a.window, "less")
            // the third hashtag, tapped where it stands in the text
            val n = nodes(a.window).first { "handmade" in it.text }; val got = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); n.n.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(got); val at = got[0].layoutInput.text.text.indexOf("#handmade") + 3; val b = got[0].getBoundingBox(at)
            val p = n.n.positionInWindow; if (p.y + b.center.y < n.r.bottom) { press(a.window, p.x + b.center.x, p.y + b.center.y); assertEquals(listOf("handmade"), tags) } else println("SHOT the tag is below the fold on $size")
            tap(a.window, "less"); live(300); has(a.window, "more"); assertEquals("the video did not stop", 0, paused); a.finish(); live(200)
        }
    }

    // ---------------------------------------------------------------- small things

    @Test fun words() {
        assertEquals("abc_12-X", videoLink(" https://v.clipverse.click/s/abc_12-X ")); assertEquals("abcd", videoLink("clipverse.click/watch/abcd/")); assertEquals(null, videoLink("look https://v.clipverse.click/s/abcd")); assertEquals(null, videoLink("https://evil.click/s/abcd"))
        for (t in listOf("❤️", "😂😂", "👍🏽", "👨‍👩‍👧", "🇵🇰", "🔥 🔥")) assertTrue(t, onlyEmoji(t)); for (t in listOf("", "hi 😂", "123", "!!", "😂😂😂😂😂😂")) assertFalse(t, onlyEmoji(t))
        assertEquals("now", ChatTime.short(now - 5000, now)); assertEquals("5m", ChatTime.short(now - 5 * 60_000, now)); assertEquals("Today", ChatTime.dayName(now)); assertEquals("Yesterday", ChatTime.dayName(now - 86_400_000)); assertEquals("Yesterday", ChatTime.short(now - 86_400_000, now))
        assertEquals("a_b", Chats.id("b", "a")); assertEquals("a", Chats.other("a_b", "b")); assertEquals(720 to 1280, VideoSaver.size(1080, 1920)); assertEquals(540 to 960, VideoSaver.size(360, 640)); assertEquals(960 to 720, VideoSaver.size(1440, 1080)); assertEquals("@Hina Malik", VideoSaver.cleanName(" @Hina   Malik "))
        val b = ChatHub.sort(chats.value, "me", setOf("user6"), setOf("user9")); assertEquals(listOf("user1", "user6", "user2", "user3", "user7", "user4"), b.chats.map { it.other }); assertTrue(b.requests.isEmpty()); assertEquals(3, b.unread)
    }
    private companion object { const val NORMAL = "w393dp-h852dp-420dpi"; const val SMALL = "w320dp-h568dp-320dpi"; const val TALL = "w393dp-h1700dp-320dpi" }
}
