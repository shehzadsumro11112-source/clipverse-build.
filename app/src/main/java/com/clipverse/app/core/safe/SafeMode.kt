package com.clipverse.app.core.safe

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.CommentRule
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.SafePrefs
import com.clipverse.app.data.model.SafePublic
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Safe Mode of the person who is logged in, and what other people want to have hidden under their videos. */
object SafeMode {
    private val _prefs = MutableStateFlow(SafePrefs())
    val prefs: StateFlow<SafePrefs> = _prefs
    private var uid = ""

    /** Loads my choices once per login. */
    suspend fun ensure(me: String) {
        if (me == uid) return
        uid = me; _prefs.value = SafePrefs()
        if (me.isNotBlank()) { val p = ServiceLocator.videos.loadSafe(me); if (uid == me) _prefs.value = p }
    }

    suspend fun save(me: String, p: SafePrefs): Result<Unit> {
        val before = _prefs.value; _prefs.value = p; uid = me
        return ServiceLocator.videos.saveSafe(me, p).onSuccess { open.remove(me) }.onFailure { if (_prefs.value == p) _prefs.value = before }
    }

    // ---- other people's wishes, kept for ten minutes
    private val open = ConcurrentHashMap<String, Pair<Long, SafePublic>>()
    suspend fun of(owner: String): SafePublic {
        open[owner]?.takeIf { System.currentTimeMillis() - it.first < 600_000L }?.let { return it.second }
        return ServiceLocator.videos.safeOf(owner).also { open[owner] = System.currentTimeMillis() to it }
    }

    // ---- comments
    private val known = ConcurrentHashMap<String, Boolean>()
    private fun rude(t: String): Boolean { if (known.size > 4000) known.clear(); return known.getOrPut(t) { SafeText.rude(t) } }
    fun hides(c: CvComment, s: SafePublic): Boolean =
        rude(c.text) || (s.prints.isNotEmpty() && SafeText.hasOwn(c.text, s.prints)) || (s.hideContact && SafeText.asksForContact(c.text))

    /** the comments split into those that are shown and those that are hidden */
    class Split(val shown: List<CvComment>, val hidden: List<CvComment>)
    suspend fun split(v: ShortVideo, myUid: String): Split = withContext(Dispatchers.Default) {
        val s = of(v.uid)
        // my own comment stays visible for me; nobody is told that it is hidden for the others
        val (hid, shown) = v.comments.partition { it.uid != myUid && it.uid != v.uid && hides(it, s) }
        Split(shown, hid)
    }

    fun mayComment(v: ShortVideo, myUid: String, follower: Boolean): Boolean = when {
        myUid.isNotBlank() && v.uid == myUid -> true
        v.commentRule == CommentRule.OFF -> false
        v.commentRule == CommentRule.FOLLOWERS -> follower
        else -> true
    }
}

/** Small jobs that must finish although the page that started them is closed (delete, block). */
object SafeWork {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    fun run(job: suspend () -> Unit) { scope.launch { runCatching { job() } } }
}

/** null = still being sorted */
@Composable
fun rememberSplit(v: ShortVideo, myUid: String): State<SafeMode.Split?> = produceState<SafeMode.Split?>(null, v.id, v.comments, myUid) { value = SafeMode.split(v, myUid) }

/** Loads my Safe Mode choices as soon as somebody is logged in. */
@Composable
fun SafeModeLoader(uid: String) { LaunchedEffect(uid) { SafeMode.ensure(uid) } }

/** While a video that is not public is on the screen, nobody can take a screenshot or record the screen. */
@Composable
fun NoScreenshots(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on, view) {
        val w = if (!on) null else (view.parent as? DialogWindowProvider)?.window ?: view.context.activity()?.window
        w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }
