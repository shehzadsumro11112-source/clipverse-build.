package com.clipverse.app.feature.profile

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.chat.ChatHub
import com.clipverse.app.core.util.ImageUtil
import com.clipverse.app.data.model.CvNotification
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** One screen, any person: my own profile (edit) or someone else's (follow). */
class ProfileViewModel(app: Application) : AndroidViewModel(app) {
    private val profiles = ServiceLocator.profiles
    private val videosRepo = ServiceLocator.videos
    private val auth = ServiceLocator.auth

    var uid by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var user by mutableStateOf<ProfileUser?>(null)
        private set
    var followers by mutableStateOf(0L)
        private set
    var iFollow by mutableStateOf(false)
        private set
    var videos by mutableStateOf<List<ShortVideo>>(emptyList())
        private set
    var liked by mutableStateOf<List<ShortVideo>?>(null)
        private set
    var saved by mutableStateOf<List<ShortVideo>?>(null)
        private set
    /** Your own videos hidden by the copyright check (only on your own profile). */
    var hiddenVideos by mutableStateOf<List<com.clipverse.app.core.util.HiddenVideosApi.Hidden>>(emptyList())
        private set
    var tab by mutableStateOf(0) // 0 Videos (long), 1 Shorts, 2 Liked, 3 Saved
        private set
    var saving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    var notifs by mutableStateOf<List<CvNotification>>(emptyList())
        private set
    var blockedNames by mutableStateOf<List<Pair<String, String>>?>(null)
        private set

    /** Only admins see the Admin Panel entry in the menu (the database rules protect the data anyway). */
    var isAdmin by mutableStateOf(false)
        private set

    /** Creator Earning Program: true only after ClipVerse approved this creator (own profile only). */
    var monetizationApproved by mutableStateOf(false)
        private set

    val unread: Int get() = notifs.count { !it.read }

    val isMe: Boolean get() = uid.isNotBlank() && uid == auth.user.value?.uid

    fun consumeMessage() {
        message = null
    }

    fun load(target: String) {
        if (target == uid && user != null) return
        uid = target
        reload()
    }

    fun reload() {
        val target = uid
        if (target.isBlank()) return
        viewModelScope.launch {
            loading = true
            error = null
            try {
                // the newest photo and name also for the feed and the comments
                user = profiles.loadUser(target)?.also { com.clipverse.app.core.util.UserCache.put(it) }
                followers = profiles.countFollowers(target)
                videos = profiles.videosBy(target)
                liked = null
                saved = null
                val me = auth.user.value
                iFollow = if (me != null && me.uid != target) target in videosRepo.loadFollowing(me.uid) else false
                // Safe Mode: my own videos that are not public; or the followers' videos of somebody I follow
                val more = if (me?.uid == target) videosRepo.videosNotPublic(target, com.clipverse.app.data.model.Audience.FOLLOWERS) + videosRepo.videosNotPublic(target, com.clipverse.app.data.model.Audience.ONLY_ME)
                    else if (iFollow) videosRepo.videosNotPublic(target, com.clipverse.app.data.model.Audience.FOLLOWERS) else emptyList()
                if (more.isNotEmpty()) videos = (videos + more).sortedByDescending { it.createdAt }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load this profile. Check your internet and try again."
            }
            loading = false
            loadTabIfNeeded()
            loadNotifs()
            val meNow = auth.user.value
            monetizationApproved = if (meNow != null && meNow.uid == target) com.clipverse.app.feature.library.CreatorProgram.status(target) == "approved" else false
            isAdmin = if (meNow != null && meNow.uid == target) com.clipverse.app.feature.admin.AdminRepository().isAdmin(target) else false
            hiddenVideos = if (meNow != null && meNow.uid == target) com.clipverse.app.core.util.HiddenVideosApi.load() else emptyList()
        }
    }

    /** Monetization toggle under a video (shown on your own profile). Updates the screen at once, undoes it when saving fails. */
    fun setMonetized(videoId: String, on: Boolean) {
        if (!monetizationApproved) { message = "Monetization is locked until you reach 500 Verscribers + 5000 Views and ClipVerse approves your application."; return }
        videos = videos.map { if (it.id == videoId) it.copy(monetized = on) else it }
        viewModelScope.launch {
            videosRepo.setMonetized(videoId, on).onFailure {
                videos = videos.map { v -> if (v.id == videoId) v.copy(monetized = !on) else v }
                message = "Could not change monetization. Check your internet and try again."
            }
        }
    }

    /** The privacy of a video was changed: reload, because it may lie in another place now. */
    fun privacyChanged() { reload(); com.clipverse.app.feature.upload.UploadManager.bump() }

    fun deleteVideo(v: ShortVideo) {
        val before = videos
        videos = videos.filter { it.id != v.id }
        viewModelScope.launch {
            videosRepo.deleteVideo(v.id).onSuccess { message = "Video deleted"; com.clipverse.app.feature.upload.UploadManager.bump() }
                .onFailure { videos = before; message = "Could not delete this video. Try again." }
        }
    }

    fun loadNotifs() {
        val me = auth.user.value ?: return
        if (!isMe) return
        viewModelScope.launch { notifs = profiles.loadNotifications(me.uid) }
    }

    fun markRead(id: String) {
        notifs = notifs.map { if (it.id == id) it.copy(read = true) else it }
        viewModelScope.launch { profiles.markNotificationRead(id) }
    }

    fun markAllRead() {
        val pending = notifs.filter { !it.read }
        notifs = notifs.map { it.copy(read = true) }
        viewModelScope.launch { pending.forEach { profiles.markNotificationRead(it.id) } }
    }

    fun togglePrivate() {
        val me = auth.user.value ?: return
        val old = user?.isPrivate == true
        user = user?.copy(isPrivate = !old)
        viewModelScope.launch {
            profiles.setPrivate(me.uid, !old).fold(
                onSuccess = { message = if (!old) "Profile is now Private" else "Profile is now Public" },
                onFailure = {
                    user = user?.copy(isPrivate = old)
                    message = "Could not change this. Try again."
                }
            )
        }
    }

    fun loadBlockedList() {
        val me = auth.user.value ?: return
        viewModelScope.launch {
            val ids = videosRepo.loadBlocked(me.uid)
            blockedNames = ids.map { it to videosRepo.loadProfileName(it).ifBlank { "User" } }
        }
    }

    fun unblock(target: String) {
        val me = auth.user.value ?: return
        blockedNames = blockedNames?.filter { it.first != target }
        viewModelScope.launch {
            videosRepo.setBlocked(me.uid, target, false).onSuccess { message = "Unblocked"; ChatHub.blocked(target, false) }
        }
    }

    fun selectTab(t: Int) {
        tab = t
        loadTabIfNeeded()
    }

    private fun loadTabIfNeeded() {
        if (!isMe) return
        if (tab == 2 && liked == null) viewModelScope.launch {
            liked = try { profiles.likedBy(uid) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        }
        if (tab == 3 && saved == null) viewModelScope.launch {
            saved = try { profiles.savedBy(uid) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        }
    }

    fun toggleFollow() {
        val me = auth.user.value ?: return
        val target = uid
        if (target.isBlank() || target == me.uid) return
        val want = !iFollow
        iFollow = want
        ChatHub.followed(target, want)
        followers = (followers + if (want) 1 else -1).coerceAtLeast(0)
        viewModelScope.launch {
            videosRepo.setFollow(me.uid, target, want).onFailure {
                iFollow = !want
                ChatHub.followed(target, !want)
                followers = (followers + if (want) -1 else 1).coerceAtLeast(0)
                message = "Could not update follow. Try again."
            }.onSuccess {
                if (want) videosRepo.notify(target, me.uid, me.name.ifBlank { "User" }, "follow", "", "")
            }
        }
    }

    /** Edit Profile: bio always; photo / cover only when a new picture was chosen; [removePhoto] clears the photo. */
    fun saveProfile(newName: String, bio: String, newPhoto: Uri?, newCover: Uri?, removePhoto: Boolean, onDone: () -> Unit) {
        val me = auth.user.value ?: return
        if (saving) return
        val cleanName = newName.trim().replace(Regex("\\s+"), " ").take(40)
        if (cleanName.length < 2) { message = "Name must be at least 2 letters."; return }
        saving = true
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val photo = when {
                    newPhoto != null -> ImageUtil.toAvatar(ctx, newPhoto)
                    removePhoto -> ""
                    else -> null
                }
                val cover = if (newCover != null) ImageUtil.toCover(ctx, newCover) else null
                val name = cleanName
                profiles.saveProfile(me.uid, name, bio.trim().take(200), photo, cover).fold(
                    onSuccess = {
                        user = profiles.loadUser(me.uid)?.also { com.clipverse.app.core.util.UserCache.put(it) }
                        message = "Profile saved."
                        onDone()
                    },
                    onFailure = { message = "Could not save your profile. Try again." }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "This picture could not be used. Please choose another one."
            }
            saving = false
        }
    }
}
