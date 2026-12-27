package com.clipverse.app.feature.watch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.chat.ChatHub
import com.clipverse.app.core.util.UserCache
import com.clipverse.app.core.util.ViewTracker
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.feature.shorts.CommentOps
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** One watched video: its data, channel, Up Next list, and like / subscribe / save / comment actions. */
class WatchViewModel : ViewModel() {
    private val repo = ServiceLocator.videos
    private val auth = ServiceLocator.auth

    var videoId by mutableStateOf("")
        private set
    var video by mutableStateOf<ShortVideo?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var channel by mutableStateOf<ProfileUser?>(null)
        private set
    var upNext by mutableStateOf<List<ShortVideo>>(emptyList())
        private set
    var following by mutableStateOf<Set<String>>(emptySet())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    val me get() = auth.user.value

    fun consumeMessage() {
        message = null
    }

    fun load(id: String) {
        if (id == videoId && video != null) return
        videoId = id
        video = null
        loading = true
        error = null
        upNext = emptyList()
        viewModelScope.launch {
            try {
                val v = repo.getVideo(id)
                if (v == null) {
                    error = "This video is not available."
                    loading = false
                    return@launch
                }
                video = v
                loading = false
                if (ViewTracker.seen.add(v.id)) launch { repo.countView(v.id) }
                launch { channel = UserCache.get(v.uid) }
                launch { loadUpNext(v) }
                auth.user.value?.let { u -> launch { following = repo.loadFollowing(u.uid) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load this video. Check your internet and try again."
                loading = false
            }
        }
    }

    private suspend fun loadUpNext(current: ShortVideo) {
        try {
            val acc = LinkedHashMap<String, ShortVideo>()
            var cursor: Any? = null
            var tries = 0
            while (acc.size < 12 && tries < 4) {
                val page = repo.loadLongs(cursor, 20)
                page.items.filter { it.id != current.id }.forEach { acc[it.id] = it }
                cursor = page.cursor
                tries++
                if (page.endReached) break
            }
            upNext = acc.values.toList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Up Next stays empty
        }
    }

    fun isLiked(): Boolean = video?.let { v -> me?.uid?.let { it in v.likedBy } } == true
    fun isSaved(): Boolean = video?.let { v -> me?.uid?.let { it in v.savedBy } } == true
    fun canFollow(): Boolean = video?.let { it.uid.isNotBlank() && it.uid != me?.uid } == true
    fun commentDeleted(cid: String) = setLocal { it.copy(comments = it.comments.filterNot { c -> c.cid == cid || c.re == cid }) }
    fun isFollowing(): Boolean = video?.uid?.let { it in following } == true

    fun toggleLike() {
        val v = video ?: return
        val u = me ?: return
        val want = u.uid !in v.likedBy
        setLocal { it.copy(likedBy = if (want) (it.likedBy - u.uid) + u.uid else it.likedBy - u.uid) }
        viewModelScope.launch {
            repo.setLike(v.id, u.uid, want).onFailure {
                setLocal { x -> x.copy(likedBy = if (want) x.likedBy - u.uid else (x.likedBy - u.uid) + u.uid) }
                message = "Could not update your like. Try again."
            }
        }
    }

    fun toggleSave() {
        val v = video ?: return
        val u = me ?: return
        val want = u.uid !in v.savedBy
        setLocal { it.copy(savedBy = if (want) (it.savedBy - u.uid) + u.uid else it.savedBy - u.uid) }
        viewModelScope.launch {
            repo.setSave(v.id, u.uid, want).onFailure {
                setLocal { x -> x.copy(savedBy = if (want) x.savedBy - u.uid else (x.savedBy - u.uid) + u.uid) }
                message = "Could not save the video. Try again."
            }.onSuccess {
                if (want) message = "Saved."
            }
        }
    }

    fun toggleFollow() {
        val v = video ?: return
        val u = me ?: return
        if (!canFollow()) return
        val want = v.uid !in following
        following = if (want) following + v.uid else following - v.uid
        ChatHub.followed(v.uid, want)
        viewModelScope.launch {
            repo.setFollow(u.uid, v.uid, want).onFailure {
                following = if (want) following - v.uid else following + v.uid
                ChatHub.followed(v.uid, !want)
                message = "Could not update subscribe. Try again."
            }.onSuccess {
                if (want) repo.notify(v.uid, u.uid, u.name.ifBlank { "User" }, "follow", "", "")
            }
        }
    }

    fun report(reason: String) {
        val v = video ?: return; val u = me ?: return
        message = "Thanks. We will review this video."
        viewModelScope.launch { repo.reportVideo(v.id, v.uid, u.uid, reason) }
    }

    fun block(then: () -> Unit) {
        val v = video ?: return; val u = me ?: return; if (v.uid.isBlank() || v.uid == u.uid) return; ChatHub.blocked(v.uid)
        viewModelScope.launch {
            repo.setBlocked(u.uid, v.uid, true).onSuccess { message = "@" + v.user + " is blocked. You can undo it in your profile: Safe Mode > Blocked users."; kotlinx.coroutines.delay(600); then() }
                .onFailure { ChatHub.blocked(v.uid, false); message = "Could not block this creator. Try again." }
        }
    }

    fun comment(text: String, replyTo: CvComment? = null) {
        val v = video ?: return
        val u = me ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            val name = repo.loadProfileName(u.uid).ifBlank { u.name }.ifBlank { "User" }
            val c = CommentOps.build(u.uid, name, text, replyTo)
            setLocal { it.copy(comments = it.comments + c) }
            CommentOps.send(repo, v, c, replyTo).onFailure {
                setLocal { x -> x.copy(comments = x.comments - c) }
                message = "Could not send your comment. Try again."
            }
        }
    }

    fun likeComment(c: CvComment) {
        val v = video ?: return
        val u = me ?: return
        val on = u.uid !in c.lk
        setLocal { it.copy(comments = CommentOps.withLike(it.comments, c.cid, u.uid, on)) }
        viewModelScope.launch {
            val name = repo.loadProfileName(u.uid).ifBlank { u.name }.ifBlank { "User" }
            CommentOps.like(repo, v, c, u.uid, name, on).onFailure {
                setLocal { x -> x.copy(comments = CommentOps.withLike(x.comments, c.cid, u.uid, !on)) }
            }
        }
    }

    private fun setLocal(change: (ShortVideo) -> ShortVideo) {
        video = video?.let(change)
    }
}
