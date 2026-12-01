package com.clipverse.app.feature.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.upload.UploadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Home = the list of Long videos (newest first), loaded page by page. */
class HomeViewModel : ViewModel() {
    private val repo = ServiceLocator.videos

    var items by mutableStateOf<List<ShortVideo>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var seeAll by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    private var following by mutableStateOf<Set<String>>(emptySet())
    private var blocked by mutableStateOf<Set<String>>(emptySet())
    private var hidden by mutableStateOf<Set<String>>(emptySet())
    private val auth = ServiceLocator.auth

    val me get() = auth.user.value

    /** The list under "Trending": most viewed / liked first */
    private fun score(v: ShortVideo) = v.views + v.likedBy.size * 5L
    private val allowed: List<ShortVideo>
        get() = items.filter { it.uid !in blocked && it.id !in hidden }
    val feed: List<ShortVideo>
        get() = if (seeAll) allowed.sortedByDescending { score(it) } else allowed
    val trending: List<ShortVideo>
        get() = allowed.sortedByDescending { score(it) }.take(8)

    /** Round "stories" row: the creators of the loaded videos (same idea as the website). */
    val creators: List<Pair<String, String>>
        get() = allowed.filter { it.uid.isNotBlank() }.distinctBy { it.uid }.take(30).map { it.uid to it.user }

    fun iFollow(v: ShortVideo) = v.uid in following
    fun isMine(v: ShortVideo) = v.uid.isNotBlank() && v.uid == me?.uid
    fun isLiked(v: ShortVideo) = me?.uid?.let { it in v.likedBy } == true
    fun isSaved(v: ShortVideo) = me?.uid?.let { it in v.savedBy } == true
    fun consumeMessage() { message = null }

    private fun update(id: String, f: (ShortVideo) -> ShortVideo) {
        items = items.map { if (it.id == id) f(it) else it }
    }

    fun like(v: ShortVideo) {
        val u = me ?: return
        val want = u.uid !in v.likedBy
        update(v.id) { it.copy(likedBy = if (want) it.likedBy + u.uid else it.likedBy - u.uid) }
        viewModelScope.launch {
            repo.setLike(v.id, u.uid, want).onFailure {
                update(v.id) { x -> x.copy(likedBy = if (want) x.likedBy - u.uid else x.likedBy + u.uid) }
            }.onSuccess {
                if (want && v.uid != u.uid) repo.notify(v.uid, u.uid, u.name.ifBlank { "User" }, "like", v.id, "")
            }
        }
    }

    fun save(v: ShortVideo) {
        val u = me ?: return
        val want = u.uid !in v.savedBy
        update(v.id) { it.copy(savedBy = if (want) it.savedBy + u.uid else it.savedBy - u.uid) }
        message = if (want) "Saved" else "Removed from saved"
        viewModelScope.launch {
            repo.setSave(v.id, u.uid, want).onFailure {
                update(v.id) { x -> x.copy(savedBy = if (want) x.savedBy - u.uid else x.savedBy + u.uid) }
            }
        }
    }

    fun toggleFollow(v: ShortVideo) {
        val u = me ?: return
        if (v.uid.isBlank() || v.uid == u.uid) return
        val want = v.uid !in following
        following = if (want) following + v.uid else following - v.uid
        viewModelScope.launch {
            repo.setFollow(u.uid, v.uid, want).onFailure {
                following = if (want) following - v.uid else following + v.uid
            }.onSuccess {
                if (want) repo.notify(v.uid, u.uid, u.name.ifBlank { "User" }, "follow", "", "")
            }
        }
    }

    fun report(v: ShortVideo, reason: String) {
        val u = me ?: return
        hidden = hidden + v.id
        message = "Thanks. We will review this video."
        viewModelScope.launch { repo.reportVideo(v.id, v.uid, u.uid, reason) }
    }

    fun block(v: ShortVideo) {
        val u = me ?: return
        if (v.uid.isBlank() || v.uid == u.uid) return
        blocked = blocked + v.uid
        message = "@" + v.user + " blocked. You can undo it on the ClipVerse website: Menu > Blocked users."
        viewModelScope.launch { repo.setBlocked(u.uid, v.uid, true).onFailure { blocked = blocked - v.uid } }
    }

    private fun loadMine() {
        val u = me
        if (u == null) {
            following = emptySet(); blocked = emptySet()
            return
        }
        viewModelScope.launch {
            following = repo.loadFollowing(u.uid)
            blocked = repo.loadBlocked(u.uid)
        }
    }

    private var cursor: Any? = null
    private var endReached = false
    private var loadingMore = false

    init {
        load()
        loadMine()
        viewModelScope.launch {
            var first = true
            auth.user.collect { if (first) first = false else loadMine() }
        }
        // a new video was just uploaded: refresh the list
        viewModelScope.launch {
            var first = true
            UploadManager.published.collect { if (first) first = false else load() }
        }
    }

    fun load() {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                cursor = null
                endReached = false
                val acc = LinkedHashMap<String, ShortVideo>()
                fetchInto(acc, 8)
                items = acc.values.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load videos. Check your internet and try again."
            }
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || endReached || loading) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val acc = LinkedHashMap<String, ShortVideo>()
                items.forEach { acc[it.id] = it }
                fetchInto(acc, acc.size + 6)
                items = acc.values.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // next scroll tries again
            }
            loadingMore = false
        }
    }

    private suspend fun fetchInto(acc: MutableMap<String, ShortVideo>, wanted: Int) {
        var tries = 0
        while (acc.size < wanted && !endReached && tries < 6) {
            val page = repo.loadLongs(cursor, 20)
            page.items.forEach { acc[it.id] = it }
            cursor = page.cursor
            endReached = page.endReached
            tries++
        }
    }
}
