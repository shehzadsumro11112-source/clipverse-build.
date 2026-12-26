package com.clipverse.app.feature.shorts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.CvUser
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.CancellationException
import com.clipverse.app.data.model.SoundRef
import com.clipverse.app.feature.sounds.SoundHub
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/** Holds the feed list, likes and follows. The screen only reads these values and calls the functions. */
class ShortsViewModel : ViewModel() {
    private val repo = ServiceLocator.videos
    private val auth = ServiceLocator.auth

    /** Every Short loaded so far (newest first). */
    private var feed by mutableStateOf<List<ShortVideo>>(emptyList())

    /** "foryou" = everything, "following" = only creators I follow. */
    var tab by mutableStateOf("foryou")
        private set

    /** What the pager shows for the selected tab. */
    val items: List<ShortVideo>
        get() {
            val visible = feed.filter { it.uid !in blocked && it.id !in hidden }
            return if (tab != "following") visible
            else (visible.filter { it.uid in following } + forFollowers.filter { it.uid !in blocked && it.id !in hidden && it.uid in following }).sortedByDescending { it.createdAt }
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
                endReached = false
                val acc = LinkedHashMap<String, ShortVideo>()
                // the first Short shows as soon as it is found; the next ones load right after (swipe-ready)
                fetchInto(acc, wanted = 1)
                feed = acc.values.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load videos. Check your internet and try again."
            }
            loading = false
            loadForFollowers()
        }
    }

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
        feed = if (now.isPublic && now.id == old.id) feed.map { if (it.id == old.id) now else it } else feed.filter { it.id != old.id }
        com.clipverse.app.feature.upload.UploadManager.bump()
    }

    fun commentDeleted(id: String, cid: String) = update(id) { it.copy(comments = it.comments.filterNot { c -> c.cid == cid || c.re == cid }) }
    fun blockedPerson(uid: String) { blocked = blocked + uid }

    /** changes one video, wherever it is in the lists */
    private fun update(id: String, change: (ShortVideo) -> ShortVideo) {
        feed = feed.map { if (it.id == id) change(it) else it }
        if (forFollowers.any { it.id == id }) forFollowers = forFollowers.map { if (it.id == id) change(it) else it }
    }

    /** Called by the screen every time a new Short settles; loads the next page when the end is near. */
    fun onPageSettled(page: Int) {
        val v = items.getOrNull(page) ?: return
        if (counted.add(v.id)) viewModelScope.launch { repo.countView(v.id) }
        if (page >= items.size - 4) loadMore()
    }

    private fun loadMore() {
        if (loadingMore || endReached || loading) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val acc = LinkedHashMap<String, ShortVideo>()
                feed.forEach { acc[it.id] = it }
                fetchInto(acc, wanted = acc.size + 5)
                feed = acc.values.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // keep what we have; the next swipe near the end tries again
            }
            loadingMore = false
        }
    }

    /** Firestore pages hold both Shorts and long videos, so keep fetching until enough Shorts are found. */
    private suspend fun fetchInto(acc: MutableMap<String, ShortVideo>, wanted: Int) {
        var tries = 0
        while (acc.size < wanted && !endReached && tries < 5) {
            val page = repo.loadShorts(cursor, 10)      // 10 at a time, not 100 at once
            page.items.forEach { acc[it.id] = it }
            cursor = page.cursor
            endReached = page.endReached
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
        viewModelScope.launch {
            repo.setLike(v.id, u.uid, want).onFailure {
                setLikedLocal(v.id, u.uid, !want)
                message = "Could not update your like. Try again."
            }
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
        viewModelScope.launch {
            repo.setFollow(u.uid, v.uid, want).onFailure {
                following = if (want) following - v.uid else following + v.uid
                message = "Could not update follow. Try again."
            }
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
        feed = feed.map { if (it.id == v.id) it.copy(savedBy = if (want) it.savedBy + u.uid else it.savedBy - u.uid) else it }
        message = if (want) "Saved" else "Removed from saved"
        viewModelScope.launch {
            repo.setSave(v.id, u.uid, want).onFailure {
                feed = feed.map { if (it.id == v.id) it.copy(savedBy = if (want) it.savedBy - u.uid else it.savedBy + u.uid) else it }
                message = "Could not update saved videos. Try again."
            }
        }
    }

    fun report(v: ShortVideo, reason: String) {
        val u = user ?: return
        hidden = hidden + v.id
        message = "Thanks. We will review this video."
        viewModelScope.launch { repo.reportVideo(v.id, v.uid, u.uid, reason) }
    }

    fun block(v: ShortVideo) {
        val u = user ?: return
        if (!canFollow(v)) return
        blocked = blocked + v.uid
        message = "@" + v.user + " is blocked. You can undo it in your profile: Safe Mode > Blocked users."
        viewModelScope.launch {
            repo.setBlocked(u.uid, v.uid, true).onFailure {
                blocked = blocked - v.uid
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
                message = if (now) "Sound saved. Find it in the editor: Music > Saved sounds." else "Sound removed from saved sounds"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Could not update your saved sounds."
            }
        }
    }

    fun delete(v: ShortVideo) {
        if (!isMine(v)) return
        val before = feed
        feed = feed.filter { it.id != v.id }
        viewModelScope.launch {
            repo.deleteVideo(v.id).onSuccess {
                message = "Video deleted"
                com.clipverse.app.feature.upload.UploadManager.bump()
            }.onFailure {
                feed = before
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
