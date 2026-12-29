package com.clipverse.app.feature.shorts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.find.VideoPool
import com.clipverse.app.core.taste.Taste
import com.clipverse.app.core.taste.TasteStore
import com.clipverse.app.feature.chat.ChatHub
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.CvUser
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import com.clipverse.app.data.model.SoundRef
import com.clipverse.app.feature.sounds.SoundHub
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds the feed ("For You" in an order made for this person), likes and follows. The screen only reads these values and calls the functions. */
class ShortsViewModel : ViewModel() {
    private val repo = ServiceLocator.videos
    private val auth = ServiceLocator.auth

    /** Every Short that came from the server in this session. */
    private var known by mutableStateOf<Map<String, ShortVideo>>(emptyMap())
    /** "For You": the ids in the order in which they are shown. What comes after the next few is put in order again after every video. */
    private var line by mutableStateOf<List<String>>(emptyList())
    private var at = 0
    /** a little chance: not the same order at every start */
    private val salt = kotlin.random.Random.nextInt(1 shl 20)
    /** what this person likes: only on this phone */
    private val taste: Taste get() = TasteStore.of(ServiceLocator.appContext, user?.uid)

    /** "foryou" = everything, in an order made for this person; "following" = only creators I follow, the newest first. */
    var tab by mutableStateOf("foryou")
        private set

    private fun shown(v: ShortVideo) = v.uid !in blocked && v.id !in hidden

    /** What the pager shows for the selected tab. */
    val items: List<ShortVideo>
        get() = if (tab != "following") line.mapNotNull { known[it] }.filter(::shown)
            else (known.values + forFollowers).filter { it.uid in following && shown(it) }.distinctBy { it.id }.sortedByDescending { it.createdAt }

    /** Puts the videos of "For You" in order; the first [keep] stay where they are, so nothing jumps while somebody watches. */
    private fun order(keep: Int) { sorting?.cancel(); val (stay, rest) = split(keep); line = (stay + taste.line(rest, following, System.currentTimeMillis(), stay, salt)).map { it.id } }

    /** The same after a swipe: a moment later and beside the screen, so that a swipe never waits for it. */
    private fun orderSoon() {
        sorting?.cancel()
        sorting = viewModelScope.launch {
            delay(450); val page = at; val (stay, rest) = split(page + 4); val t = taste.copy(); val f = following
            val tail = withContext(Dispatchers.Default) { t.line(rest, f, System.currentTimeMillis(), stay, salt) }
            if (page == at) line = (stay + tail).map { it.id }
        }
    }
    private var sorting: Job? = null

    /** what stays (with my own video that I have just posted at the top of a fresh list) and what is put in order */
    private fun split(keep: Int): Pair<List<ShortVideo>, List<ShortVideo>> {
        val me = user?.uid; val now = System.currentTimeMillis(); val all = known.values.filter(::shown)
        val stay = if (keep <= 0) emptyList() else line.mapNotNull { known[it] }.filter(::shown).take(keep); val ids = stay.mapTo(HashSet()) { it.id }; val rest = all.filter { it.id !in ids }
        val mine = if (me != null && stay.isEmpty()) rest.filter { it.uid == me && now - it.createdAt < 15 * 60_000L }.sortedByDescending { it.createdAt } else emptyList(); mine.forEach { ids += it.id }
        // my older videos only when there is not much else
        return (stay + mine) to rest.filter { it.id !in ids && (it.uid != me || all.size < 20) }
    }
    private fun learn(v: ShortVideo, by: Float, creator: Float = by) { taste.learn(v, by, creator); TasteStore.changed(ServiceLocator.appContext) }

    /** The pager tells how long a video was really playing: that is what "For You" learns most from. */
    fun watched(v: ShortVideo, ms: Long, length: Long) { taste.watched(v, ms, length, System.currentTimeMillis()); TasteStore.changed(ServiceLocator.appContext) }

    fun shared(v: ShortVideo) = learn(v, 2f)

    fun notInterested(v: ShortVideo) {
        taste.notInterested(v); TasteStore.changed(ServiceLocator.appContext); hidden = hidden + v.id; order(at + 1)
        message = "Got it. You will see less like this."
    }

    /** creators I blocked, and videos I reported (hidden for me) */
    private var blocked by mutableStateOf<Set<String>>(emptySet())
    private var hidden by mutableStateOf<Set<String>>(emptySet())
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var following by mutableStateOf<Set<String>>(emptySet())
        private set
    /** followed since the login: stays when the list from the server is a moment older */
    private var justNow: Set<String> = emptySet()

    /** One-shot English message for a toast (screen shows it, then calls [consumeMessage]). */
    var message by mutableStateOf<String?>(null)
        private set

    private var cursor: Any? = null
    private var endReached = false
    private var loadingMore = false
    private val counted get() = com.clipverse.app.core.util.ViewTracker.seen
    private var myName = ""
    /** the makers of these videos already know that I like them */
    private val told = HashSet<String>()

    val user: CvUser? get() = auth.user.value

    /** Safe Mode: videos that creators I follow made only for their followers. They are shown in "Following", not in "For you". */
    private var forFollowers by mutableStateOf<List<ShortVideo>>(emptyList())
    private var followersAskedAt = 0L
    private var followersAskedFor: Set<String> = emptySet()

    // stays below every field that it uses: it runs at once
    init {
        load()
        // a video was just uploaded and is ready: reload so it shows up in the feed
        viewModelScope.launch {
            var first = true
            com.clipverse.app.feature.upload.UploadManager.published.collect {
                if (first) first = false else load()
            }
        }
        viewModelScope.launch {
            auth.user.collect { u ->
                if (u == null) justNow = emptySet()
                following = if (u == null) emptySet() else repo.loadFollowing(u.uid) + justNow
                blocked = if (u == null) emptySet() else repo.loadBlocked(u.uid)
                if (line.isNotEmpty()) order(at + 3)                 // the taste and the people of this person
                if (u != null) SoundHub.ensureLoaded(u.uid)
                com.clipverse.app.core.safe.SafeMode.ensure(u?.uid.orEmpty())
                myName = if (u == null) "" else repo.loadProfileName(u.uid)
                loadForFollowers()
            }
        }
    }

    fun selectTab(t: String) {
        if (tab == t) return
        tab = t
        if (t == "following") viewModelScope.launch { loadForFollowers() }
        // creators I follow may be far down the list: keep loading until a few Shorts are found
        if (t == "following" && items.size < 3) loadMore()
    }

    fun consumeMessage() {
        message = null
    }

    fun load() {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                cursor = null
                endReached = false; at = 0
                val acc = LinkedHashMap<String, ShortVideo>()
                // the newest ones and the most watched ones at the same time; the first Short shows as soon as they are here
                kotlinx.coroutines.coroutineScope {
                    val top = async { kotlinx.coroutines.withTimeoutOrNull(3500) { popular() } ?: emptyList() }
                    fetchInto(acc, wanted = 1, page = 10)
                    top.await().forEach { if (it.id !in acc) acc[it.id] = it }
                }
                known = acc; line = emptyList(); order(0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load videos. Check your internet and try again."
            }
            loading = false
            loadForFollowers()
            if (error == null) loadMore()                            // something to choose from
        }
    }

    private suspend fun popular(): List<ShortVideo> = try { repo.loadTop(40).filter { it.type == "short" } } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }

    private suspend fun loadForFollowers() {
        val now = System.currentTimeMillis()
        if (following.isEmpty() || user == null) { forFollowers = emptyList(); return }
        // asked only when somebody looks at "Following": one small question per creator, at most 20, and not again for five minutes
        if (tab != "following") return
        if (following == followersAskedFor && now - followersAskedAt < 300_000L) return
        followersAskedFor = following; followersAskedAt = now
        val found = kotlinx.coroutines.coroutineScope {
            following.take(20).map { uid -> async { repo.videosNotPublic(uid, com.clipverse.app.data.model.Audience.FOLLOWERS).filter { it.type == "short" }.take(10) } }.awaitAll().flatten()
        }
        forFollowers = found.sortedByDescending { it.createdAt }
    }

    /** A video was changed on the Privacy page (its id is new when it moved to another place). */
    fun privacyChanged(old: ShortVideo, now: ShortVideo) {
        known = if (now.isPublic && now.id == old.id) known + (now.id to now) else known - old.id
        if (now.isPublic && now.id == old.id) VideoPool.change(now.id) { now } else VideoPool.drop(old.id)
        com.clipverse.app.feature.upload.UploadManager.bump()
    }

    fun commentDeleted(id: String, cid: String) = update(id) { it.copy(comments = it.comments.filterNot { c -> c.cid == cid || c.re == cid }) }
    fun blockedPerson(uid: String) { blocked = blocked + uid }

    /** changes one video, wherever it is in the lists */
    private fun update(id: String, change: (ShortVideo) -> ShortVideo) {
        known[id]?.let { known = known + (id to change(it)) }
        VideoPool.change(id, change)
        if (forFollowers.any { it.id == id }) forFollowers = forFollowers.map { if (it.id == id) change(it) else it }
    }

    /** Called by the screen every time a new Short settles; the ones after the next three are put in order again, and new ones are loaded in time. */
    fun onPageSettled(page: Int) {
        val v = items.getOrNull(page) ?: return
        if (counted.add(v.id)) viewModelScope.launch { repo.countView(v.id) }
        if (tab == "following") { if (page >= items.size - 4) loadMore(); return }
        at = page; orderSoon()
        val t = taste; if (items.drop(page + 1).count { it.id !in t.seen } < 12) loadMore()
    }

    private fun loadMore() {
        if (loadingMore || endReached || loading) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val acc = LinkedHashMap<String, ShortVideo>()
                fetchInto(acc, wanted = if (tab == "following") 5 else 15, page = 20, old = known.keys)
                known = known + acc.filterKeys { it !in known }
                order(at + 4)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // keep what we have; the next swipe near the end tries again
            }
            loadingMore = false
        }
    }

    /** Firestore pages hold both Shorts and long videos, so keep fetching until enough new Shorts are found. */
    private suspend fun fetchInto(acc: MutableMap<String, ShortVideo>, wanted: Int, page: Int, old: Set<String> = emptySet()) {
        var tries = 0
        while (acc.keys.count { it !in old } < wanted && !endReached && tries < 5) {
            val p = repo.loadShorts(cursor, page)      // not everything at once
            p.items.forEach { acc[it.id] = it }; VideoPool.put(p.items)
            cursor = p.cursor
            endReached = p.endReached
            tries++
        }
    }

    // ---------- Like ----------

    fun isLiked(v: ShortVideo): Boolean {
        val u = user ?: return false
        return u.uid in v.likedBy
    }

    /** [toggle] = heart button (like/unlike). Double tap passes false = only ever likes. */
    fun like(v: ShortVideo, toggle: Boolean) {
        val u = user ?: return
        val liked = u.uid in v.likedBy
        val want = if (toggle) !liked else true
        if (want == liked) return
        setLikedLocal(v.id, u.uid, want)
        learn(v, if (want) 2f else -2f)
        viewModelScope.launch {
            repo.setLike(v.id, u.uid, want).onFailure {
                setLikedLocal(v.id, u.uid, !want)
                message = "Could not update your like. Try again."
            }.onSuccess { if (want && v.uid != u.uid && told.add(v.id)) repo.notify(v.uid, u.uid, myName.ifBlank { u.name }.ifBlank { "User" }, "like", v.id, "") }
        }
    }

    private fun setLikedLocal(id: String, uid: String, liked: Boolean) {
        update(id) { it.copy(likedBy = if (liked) (it.likedBy - uid) + uid else it.likedBy - uid) }
    }

    // ---------- Follow ----------

    fun canFollow(v: ShortVideo): Boolean = v.uid.isNotBlank() && v.uid != user?.uid

    fun toggleFollow(v: ShortVideo) {
        val u = user ?: return
        if (!canFollow(v)) return
        val want = v.uid !in following
        justNow = if (want) justNow + v.uid else justNow - v.uid
        following = if (want) following + v.uid else following - v.uid
        ChatHub.followed(v.uid, want); learn(v, if (want) 1f else -1f, creator = if (want) 3f else -3f)
        viewModelScope.launch {
            repo.setFollow(u.uid, v.uid, want).onFailure {
                following = if (want) following - v.uid else following + v.uid
                ChatHub.followed(v.uid, !want)
                message = "Could not update follow. Try again."
            }.onSuccess { if (want) repo.notify(v.uid, u.uid, myName.ifBlank { u.name }.ifBlank { "User" }, "follow", "", "") }
        }
    }

    // ---------- More menu: save, report, block, delete ----------

    fun isMine(v: ShortVideo): Boolean = v.uid.isNotBlank() && v.uid == user?.uid

    fun isSaved(v: ShortVideo): Boolean {
        val u = user ?: return false
        return u.uid in v.savedBy
    }

    fun toggleSave(v: ShortVideo) {
        val u = user ?: return
        val want = u.uid !in v.savedBy
        update(v.id) { it.copy(savedBy = if (want) it.savedBy + u.uid else it.savedBy - u.uid) }
        if (want) learn(v, 2f)
        message = if (want) "Added to your saved videos" else "Removed from saved"
        viewModelScope.launch {
            repo.setSave(v.id, u.uid, want).onFailure {
                update(v.id) { it.copy(savedBy = if (want) it.savedBy - u.uid else it.savedBy + u.uid) }
                message = "Could not update saved videos. Try again."
            }
        }
    }

    fun report(v: ShortVideo, reason: String) {
        val u = user ?: return
        hidden = hidden + v.id
        learn(v, -2f)
        message = "Thanks. We will review this video."
        viewModelScope.launch { repo.reportVideo(v.id, v.uid, u.uid, reason) }
    }

    /** an admin took it away */
    fun gone(v: ShortVideo) { hidden = hidden + v.id }

    fun block(v: ShortVideo) {
        val u = user ?: return
        if (!canFollow(v)) return
        blocked = blocked + v.uid
        ChatHub.blocked(v.uid)
        message = "@" + v.user + " is blocked. You can undo it in your profile: Safe Mode > Blocked users."
        viewModelScope.launch {
            repo.setBlocked(u.uid, v.uid, true).onFailure {
                blocked = blocked - v.uid
                ChatHub.blocked(v.uid, false)
                message = "Could not block this creator. Try again."
            }
        }
    }

    fun isSoundSaved(v: ShortVideo): Boolean = SoundHub.isSaved(SoundRef.of(v))

    fun toggleSaveSound(v: ShortVideo) {
        val u = user ?: return
        viewModelScope.launch {
            try {
                val now = SoundHub.toggleSaved(u.uid, SoundRef.of(v))
                if (now) learn(v, 1.5f)
                message = if (now) "Sound saved. You find it under Add sound > Saved." else "Sound removed from saved sounds"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Could not update your saved sounds."
            }
        }
    }

    fun delete(v: ShortVideo) {
        if (!isMine(v)) return
        val before = known
        known = known - v.id; VideoPool.drop(v.id)
        viewModelScope.launch {
            repo.deleteVideo(v.id).onSuccess {
                message = "Video deleted"
                com.clipverse.app.feature.upload.UploadManager.bump()
            }.onFailure {
                known = before
                message = "Could not delete this video. Try again."
            }
        }
    }

    // ---------- Comment ----------

    fun comment(v: ShortVideo, text: String, replyTo: CvComment? = null) {
        val u = user ?: return
        if (text.isBlank()) return
        val name = myName.ifBlank { u.name }.ifBlank { "User" }
        val c = CommentOps.build(u.uid, name, text, replyTo)
        update(v.id) { it.copy(comments = it.comments + c) }
        learn(v, 1.5f)
        viewModelScope.launch {
            CommentOps.send(repo, v, c, replyTo).onFailure {
                update(v.id) { x -> x.copy(comments = x.comments - c) }
                message = "Could not send your comment. Try again."
            }
        }
    }

    fun likeComment(v: ShortVideo, c: CvComment) {
        val u = user ?: return
        val name = myName.ifBlank { u.name }.ifBlank { "User" }
        val on = u.uid !in c.lk
        update(v.id) { it.copy(comments = CommentOps.withLike(it.comments, c.cid, u.uid, on)) }
        viewModelScope.launch {
            CommentOps.like(repo, v, c, u.uid, name, on).onFailure {
                update(v.id) { x -> x.copy(comments = CommentOps.withLike(x.comments, c.cid, u.uid, !on)) }
            }
        }
    }
}
