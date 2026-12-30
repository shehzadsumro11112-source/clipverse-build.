package com.clipverse.app.feature.join

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.clipverse.app.core.di.ServiceLocator
import com.google.firebase.auth.FirebaseAuth

/** What somebody without an account just wanted to do. The words on the sheet follow it. */
enum class JoinWhy { LIKE, FOLLOW, COMMENT, SAVE, SOUND, POST, BOOK, REPORT, BLOCK, SPACE, AI, BREAK, CHAT }

/** [uid] = the creator it is about, [picture] = the own video that is ready */
class JoinAsk(val why: JoinWhy, val name: String = "", val uid: String = "", val picture: android.graphics.Bitmap? = null) {
    private val who get() = name.ifBlank { "this creator" }
    val title: String get() = when (why) {
        JoinWhy.LIKE -> "You like it? Say so!"
        JoinWhy.FOLLOW -> "Follow $who?"
        JoinWhy.COMMENT -> "Say something to $who?"
        JoinWhy.SAVE -> "Keep this video?"
        JoinWhy.SOUND -> "Keep this sound?"
        JoinWhy.POST -> "Your video is ready 🎉"
        JoinWhy.BOOK -> "Write in Verse Book?"
        JoinWhy.REPORT -> "Report this video?"
        JoinWhy.BLOCK -> "Block $who?"
        JoinWhy.SPACE -> "Your own place in ClipVerse"
        JoinWhy.AI -> "Use the AI tools?"
        JoinWhy.BREAK -> "Enjoying ClipVerse?"
        JoinWhy.CHAT -> if (name.isBlank()) "Write to your friends?" else "Write to $name?"
    }
    val text: String get() = when (why) {
        JoinWhy.LIKE -> "A few seconds with Google, and your like counts."
        JoinWhy.FOLLOW -> "A few seconds with Google, and you see every new video of $who."
        JoinWhy.COMMENT -> "A few seconds with Google, then write your comment."
        JoinWhy.SAVE -> "A few seconds with Google, and you find it again on every phone."
        JoinWhy.SOUND -> "A few seconds with Google, and you find it with your saved sounds."
        JoinWhy.POST -> "A few seconds with Google and it goes out. My World shows every new video to people who do not know you yet."
        JoinWhy.BOOK -> "A few seconds with Google, then talk with everybody."
        JoinWhy.REPORT -> "A few seconds with Google, then tell us what is wrong with it."
        JoinWhy.BLOCK -> "A few seconds with Google, and you never see these videos again."
        JoinWhy.SPACE -> "Your videos, likes and followers, safe on every phone."
        JoinWhy.AI -> "They run on our own server, so they need an account. Everything else in the editor works without one."
        JoinWhy.BREAK -> "Join in a few seconds: follow people, like and post, and get your own member card."
        JoinWhy.CHAT -> "A few seconds with Google, then write a message or send a video."
    }
}

const val GIFT_DAYS = 7

/**
 * The one door to an account. Everything in ClipVerse can be watched and tried without one; only when somebody likes, follows, writes or posts
 * a small sheet asks. What the person wanted is done right after joining, nobody has to tap twice.
 */
object JoinDoor {
    var ask by mutableStateOf<JoinAsk?>(null)
        private set
    /** the welcome page is open or comes in a moment: other questions wait */
    var welcoming by mutableStateOf(false)
        internal set
    /** the login page opens with "Sign up" (true) or "Log in" (false); null = it decides itself */
    internal var signUp: Boolean? = null
    /** why the person was asked; stays until it is done, also while the login page is open */
    internal var wanted: JoinWhy? = null
        private set
    private var next: (() -> Unit)? = null
    private var closed: (() -> Unit)? = null

    fun open(why: JoinWhy, name: String = "", uid: String = "", picture: android.graphics.Bitmap? = null, onClosed: (() -> Unit)? = null, then: (() -> Unit)? = null) {
        val old = closed; closed = onClosed; next = then; wanted = why; ask = JoinAsk(why, name.trim(), uid, picture); old?.invoke()
    }

    /** A member goes on at once; a guest is asked first, and it is done right after joining. */
    fun member(why: JoinWhy, name: String = "", uid: String = "", then: () -> Unit) { if (ServiceLocator.auth.user.value != null) then() else open(why, name, uid, then = then) }

    /** the page that can show the sheet is in front (VEXORA has no such page: there only the text is shown) */
    @Volatile internal var here = false
    /** an AI tool was used without an account: the sheet opens, and the tool shows this text */
    fun needed(): IllegalStateException { if (here && ask == null) open(JoinWhy.AI); return IllegalStateException("The AI tools need an account. Join or log in, then try again.") }

    /** [keep] = the person goes on (Google or e-mail): what was wanted is done after the login */
    fun close(keep: Boolean = false) { ask = null; if (!keep) forget(); val c = closed; closed = null; c?.invoke() }

    /** the login page was left without a login */
    fun forget() { next = null; wanted = null }
    internal fun take(): (() -> Unit)? = next.also { forget() }
}

/** The invitation between two videos (never in the place of an advert): at most once a day and five times in all. */
object JoinInvite {
    private fun p(ctx: Context) = ctx.getSharedPreferences("cv_join", Context.MODE_PRIVATE)
    internal fun due(now: Long, last: Long, times: Int) = times < 5 && (now - last > 20 * 3600_000L || now < last)

    fun take(ctx: Context, now: Long = System.currentTimeMillis()): Boolean {
        val s = p(ctx); val times = s.getInt("times", 0); if (!due(now, s.getLong("asked", 0L), times)) return false
        s.edit().putLong("asked", now).putInt("times", times + 1).apply(); return true
    }

    /** true only once: the first time the app is opened on this phone */
    fun firstStart(ctx: Context): Boolean = p(ctx).let { if (it.getBoolean("hello", false)) false else { it.edit().putBoolean("hello", true).apply(); true } }

    /** every account is welcomed once on a phone, also when somebody logs out and in again right after joining */
    fun firstWelcome(ctx: Context, uid: String): Boolean = p(ctx).let { if (it.getString("welcomed", "") == uid) false else { it.edit().putString("welcomed", uid).apply(); true } }

    /** somebody has logged in on this phone before: the login page then opens as "Welcome back" */
    fun knows(ctx: Context) = p(ctx).getBoolean("member", false)
    fun remember(ctx: Context) { if (!knows(ctx)) p(ctx).edit().putBoolean("member", true).apply() }
}

/**
 * Up to version 5.11 a new member was promised [GIFT_DAYS] days without adverts. Now new members see adverts like everybody else (the adverts pay
 * for the servers), but a promise is kept: the account that is logged in when this version starts for the first time keeps its days until they end.
 */
object Gift {
    internal var madeAt: () -> Long = { runCatching { FirebaseAuth.getInstance().currentUser?.metadata?.creationTimestamp }.getOrNull() ?: 0L }
    private fun me() = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull().orEmpty()
    @Volatile private var promisedTo = ""
    internal var promised: () -> Boolean = { promisedTo.isNotEmpty() && me() == promisedTo }

    /** at the start of the app, before anybody can join: who was promised it? */
    fun begin(ctx: Context, me: String = me()) {
        val p = ctx.getSharedPreferences("cv_join", Context.MODE_PRIVATE)
        promisedTo = p.getString("promised", null) ?: me.also { p.edit().putString("promised", it).apply() }
    }

    fun until(): Long = if (!promised()) 0L else madeAt().let { if (it <= 0L) 0L else it + GIFT_DAYS * 86_400_000L }
    fun adFree(now: Long = System.currentTimeMillis()): Boolean = now < until()

    /** an account that was made a moment ago (not somebody who came back) */
    internal fun isNew(made: Long, lastLogin: Long) = made > 0L && kotlin.math.abs(lastLogin - made) < 60_000L
    /** asked right after a login; both times come from Google's clock, so a wrong clock on the phone does not matter */
    internal var justJoined: () -> Boolean = { runCatching { FirebaseAuth.getInstance().currentUser?.metadata?.let { isNew(it.creationTimestamp, it.lastSignInTimestamp) } }.getOrNull() == true }
}
